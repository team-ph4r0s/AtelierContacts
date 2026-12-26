package team.pharos.files.remote

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

object RemoteFilesBridgeFactory {
    fun create(): RemoteFilesBridge = OfflineRemoteFilesBridge
}

private object OfflineRemoteFilesBridge : RemoteFilesBridge {
    override val isSupported: Boolean = false

    @Composable
    override fun RemoteTabContent(
        onStatusMessage: (String) -> Unit,
        modifier: Modifier
    ) = Unit

    @Composable
    override fun UploadToRemoteSheet(
        localFile: File,
        onDismiss: () -> Unit,
        onStatusMessage: (String) -> Unit
    ) = Unit
}
