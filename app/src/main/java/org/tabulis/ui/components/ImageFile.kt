package org.tabulis.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tabulis.data.Wiki
import java.io.File

/** An image of the server (logo, cover) through the offline store, so it shows without network too. */
@Composable
fun rememberImageFile(wiki: Wiki?, url: String?): File? {
    val file by produceState<File?>(null, wiki, url) {
        value = if (wiki == null || url.isNullOrBlank()) null else withContext(Dispatchers.IO) { runCatching { wiki.images.get(url)?.first }.getOrNull() }
    }
    return file
}
