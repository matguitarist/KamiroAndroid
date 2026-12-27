package io.github.matguitarist.kamiro.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.Crumbs
import io.github.matguitarist.kamiro.model.StorageRoot

/** The phone's storage and the drives plugged in, by the names people know. */
@Composable
fun rememberRoots(): List<StorageRoot> {
    val app = LocalContext.current.applicationContext as KamiroApp
    val drives by app.drives.all.collectAsStateWithLifecycle()
    val home = stringResource(R.string.internal_storage)
    return remember(drives, home) { listOf(StorageRoot(Storage.home, home)) + drives.map { StorageRoot(it.path, it.name) } }
}

/** Where an item is: "Documents/Taxes", "USB drive/Photos", or the storage's name alone. */
@Composable
fun placeText(path: String): String {
    val roots = rememberRoots()
    val crumbs = Crumbs.of(path.substringBeforeLast('/'), roots).map { it.name }
    return (if (crumbs.size > 1 && path.startsWith(Storage.home)) crumbs.drop(1) else crumbs).joinToString("/")
}
