package androidx.work

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * WorkManager Android → exécution par coroutine sur desktop.
 * UpdateManager (update/UpdateManager.kt) enfile un téléchargement unique
 * « zagent-update-download » ; le WorkerCoroutine exécute la logique du
 * UpdateDownloadWorker et publie sa progression dans workInfoFlow.
 */

/** Constraints Android. */
class Constraints private constructor(val networkType: NetworkType?) {
    class Builder {
        private var requiredNetworkType: NetworkType? = null
        fun setRequiredNetworkType(t: NetworkType): Builder { requiredNetworkType = t; return this }
        fun build(): Constraints = Constraints(requiredNetworkType)
    }
    companion object {
        @JvmStatic fun none(): Constraints = Constraints(null)
    }
}

enum class NetworkType { CONNECTED, UNMETERED, METERED, NOT_REQUIRED }

/** Data des entrées/sorties du worker. */
class Data internal constructor(private val values: Map<String, Any?>) {
    fun getString(key: String): String? = values[key] as? String
    fun getLong(key: String, def: Long): Long = (values[key] as? Long) ?: def
    fun getFloat(key: String, def: Float): Float = (values[key] as? Float) ?: def
    fun getInt(key: String, def: Int): Int = (values[key] as? Int) ?: def
    fun getKeyValueMap(): Map<String, Any?> = values

    class Builder {
        private val map = mutableMapOf<String, Any?>()
        fun putString(k: String, v: String?): Builder { map[k] = v; return this }
        fun putLong(k: String, v: Long): Builder { map[k] = v; return this }
        fun putFloat(k: String, v: Float): Builder { map[k] = v; return this }
        fun putInt(k: String, v: Int): Builder { map[k] = v; return this }
        fun putAll(d: Data): Builder { map.putAll(d.getKeyValueMap()); return this }
        fun build(): Data = Data(map.toMap())
    }

    companion object {
        @JvmStatic fun empty(): Data = Data(emptyMap())
    }
}

@JvmName("workDataOf")
fun workDataOf(vararg pairs: Pair<String, Any?>): Data = Data(pairs.toMap())

enum class ExistingWorkPolicy { REPLACE, KEEP, APPEND }

class WorkInfo(val id: UUID, val state: State, val progress: Data, val outputData: Data) {
    enum class State { ENQUEUED, RUNNING, SUCCEEDED, FAILED, CANCELLED, BLOCKED }
}

/** Base des workers CoroutineWorker Android. */
abstract class CoroutineWorker(val context: Context, val params: WorkerParameters) {
    val inputData: Data get() = params.inputData
    val runAttemptCount: Int get() = params.runAttemptCount
    val applicationContext: Context get() = context.applicationContext

    /** setProgress Android → progression publiée au WorkManager desktop. */
    fun setProgress(data: Data) {
        WorkManager.getInstance(context).relayProgress(data)
    }
    abstract suspend fun doWork(): Result

    sealed class Result {
        data class Success(val output: Data) : Result()
        data class Failure(val output: Data) : Result()
        object Retry : Result()

        companion object {
            @JvmStatic fun success(output: Data = Data.empty()): Result = Success(output)
            @JvmStatic fun failure(output: Data = Data.empty()): Result = Failure(output)
            @JvmStatic fun retry(): Result = Retry
        }
    }
}

class WorkerParameters(val inputData: Data, val runAttemptCount: Int)

/** Le « WorkManager » desktop : exécuteur unique par nom. */
class WorkManager private constructor(private val scope: CoroutineScope) {
    internal lateinit var ctx: android.content.Context
    private val workers = mutableMapOf<String, Pair<UUID, MutableStateFlow<WorkInfo>>>()
    private val infos = mutableMapOf<UUID, MutableStateFlow<WorkInfo>>()

    fun <W : CoroutineWorker> enqueueUniqueWork(
        name: String,
        policy: ExistingWorkPolicy,
        request: OneTimeWorkRequest<W>
    ): UUID {
        val id = UUID.randomUUID()
        val flow = MutableStateFlow(WorkInfo(id, WorkInfo.State.ENQUEUED, Data.empty(), Data.empty()))
        infos[id] = flow
        workers[name] = Pair(id, flow)

        val worker = request.workerFactory(this@WorkManager.ctx, WorkerParameters(request.inputData, request.runAttemptCount))
        scope.launch(Dispatchers.IO) {
            flow.value = WorkInfo(id, WorkInfo.State.RUNNING, Data.empty(), Data.empty())
            runCatching { worker.doWork() }
                .onSuccess { r ->
                    flow.value = when (r) {
                        is CoroutineWorker.Result.Success -> WorkInfo(id, WorkInfo.State.SUCCEEDED, Data.empty(), r.output)
                        is CoroutineWorker.Result.Retry -> WorkInfo(id, WorkInfo.State.FAILED, Data.empty(), Data.empty())
                        is CoroutineWorker.Result.Failure -> WorkInfo(id, WorkInfo.State.FAILED, Data.empty(), r.output)
                    }
                }
                .onFailure {
                    flow.value = WorkInfo(id, WorkInfo.State.FAILED, Data.empty(), Data.empty())
                }
        }
        return id
    }

    fun getWorkInfoByIdFlow(id: UUID): Flow<WorkInfo> =
        infos[id] ?: MutableStateFlow(WorkInfo(id, WorkInfo.State.FAILED, Data.empty(), Data.empty()))

    fun cancelUniqueWork(name: String) {
        // no-op : le téléchargement annule via son propre mécanisme.
    }

    fun updateProgress(id: UUID, data: Data) {
        infos[id]?.value = WorkInfo(id, WorkInfo.State.RUNNING, data, Data.empty())
    }

    /** Relais de progression pour le worker courant (sans id exposé). */
    internal fun relayProgress(data: Data) {
        val running = infos.entries.firstOrNull { it.value.value.state == WorkInfo.State.RUNNING }
        running?.let { e -> e.value.value = WorkInfo(e.key, WorkInfo.State.RUNNING, data, Data.empty()) }
    }

    companion object {
        @Volatile private var instance: WorkManager? = null

        @JvmStatic fun getInstance(context: Context): WorkManager =
            instance ?: synchronized(this) {
                instance ?: WorkManager(CoroutineScope(SupervisorJob() + Dispatchers.IO)).also { m -> m.ctx = context; instance = m }
            }
    }
}

/** Registre global des fabriques de workers par classe (repli réflexion sinon). */
object WorkerRegistry {
    val factories = java.util.concurrent.ConcurrentHashMap<Class<*>, (Context, WorkerParameters) -> CoroutineWorker>()

    inline fun <reified W : CoroutineWorker> register(noinline factory: (Context, WorkerParameters) -> W) {
        factories[W::class.java] = factory
    }

    fun create(ctx: Context, params: WorkerParameters): CoroutineWorker {
        // Une seule fabrique enregistrée dans cette app : UpdateDownloadWorker.
        val f = factories.entries.firstOrNull() ?: error("Aucune fabrique de worker enregistrée (WorkerRegistry)")
        return f.value(ctx, params)
    }
}

/** Builder de requête (fabrique du worker conservée côté app). */
class OneTimeWorkRequestBuilder<W : CoroutineWorker>() {
    @Suppress("UNCHECKED_CAST")
    private var factory: (Context, WorkerParameters) -> W = { ctx, params ->
        @Suppress("UNCHECKED_CAST")
        val created = WorkerRegistry.create(ctx, params)
        created as W
    }

    constructor(factory: (Context, WorkerParameters) -> W) : this() {
        this.factory = factory
    }

    fun setWorkerFactory(f: (Context, WorkerParameters) -> W): OneTimeWorkRequestBuilder<W> {
        factory = f
        return this
    }
    private var input = Data.empty()
    private var constraintsValue: Constraints? = null
    private var attempts = 0

    fun setInputData(d: Data): OneTimeWorkRequestBuilder<W> { input = d; return this }
    fun setConstraints(c: Constraints): OneTimeWorkRequestBuilder<W> { constraintsValue = c; return this }
    fun setRunAttemptCount(n: Int): OneTimeWorkRequestBuilder<W> { attempts = n; return this }
    fun addTag(tag: String): OneTimeWorkRequestBuilder<W> = this

    fun build(): OneTimeWorkRequest<W> = OneTimeWorkRequest(factory, input, constraintsValue, attempts)
}

class OneTimeWorkRequest<W : CoroutineWorker>(
    val workerFactory: (Context, WorkerParameters) -> W,
    val inputData: Data,
    val constraints: Constraints?,
    val runAttemptCount: Int
) {
    val id: java.util.UUID = java.util.UUID.randomUUID()
}
