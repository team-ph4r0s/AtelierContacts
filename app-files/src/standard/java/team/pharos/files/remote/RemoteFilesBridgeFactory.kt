package team.pharos.files.remote

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File
import team.pharos.files.remote.ui.RemoteFilesScreen
import team.pharos.files.remote.ui.RemoteTransferSheet

object RemoteFilesBridgeFactory {
    fun create(): RemoteFilesBridge = StandardRemoteFilesBridge
}

private object StandardRemoteFilesBridge : RemoteFilesBridge {
    override val isSupported: Boolean = true

    @Composable
    override fun RemoteTabContent(
        onStatusMessage: (String) -> Unit,
        modifier: Modifier
    ) {
        RemoteFilesScreen(
            onStatusMessage = onStatusMessage,
            modifier = modifier
        )
    }

    @Composable
    override fun UploadToRemoteSheet(
        localFile: File,
        onDismiss: () -> Unit,
        onStatusMessage: (String) -> Unit
    ) {
        RemoteTransferSheet(
            localFile = localFile,
            onDismiss = onDismiss,
            onStatusMessage = onStatusMessage
        )
    }
}
