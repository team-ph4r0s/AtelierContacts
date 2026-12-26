package team.pharos.files.remote

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

/**
 * Flavor-isolated extension point for remote storage backends.
 * Offline builds provide a no-op implementation with zero network dependencies.
 */
interface RemoteFilesBridge {
    val isSupported: Boolean

    @Composable
    fun RemoteTabContent(
        onStatusMessage: (String) -> Unit,
        modifier: Modifier = Modifier
    )

    @Composable
    fun UploadToRemoteSheet(
        localFile: File,
        onDismiss: () -> Unit,
        onStatusMessage: (String) -> Unit
    )
}
