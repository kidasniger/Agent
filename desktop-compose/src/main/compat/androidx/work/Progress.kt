package androidx.work

/** SetProgress du worker → progression publiée dans le WorkManager desktop. */
fun CoroutineWorker.setProgress(data: Data) {
    val wm = WorkManager.getInstance(this.context)
    wm.relayProgress(data)
}
