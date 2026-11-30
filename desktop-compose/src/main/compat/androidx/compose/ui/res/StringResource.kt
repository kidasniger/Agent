package androidx.compose.ui.res

import androidx.compose.runtime.Composable

/**
 * stringResource(R.string.x) → table fr/en de l'app (StringsTable).
 * Implémentation desktop fidèle à androidx.compose.ui.res.stringResource.
 */
@Composable
fun stringResource(id: Int): String = com.zagent.app.StringsTable.resolve(id)

@Composable
fun stringResource(id: Int, vararg formatArgs: Any?): String =
    java.text.MessageFormat.format(com.zagent.app.StringsTable.resolve(id), *formatArgs)
