package team.pharos.files.remote

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

object RemoteFilesBridgeFactory {
    fun create(): RemoteFilesBridge = StandardRemoteFilesBridge
}

private object StandardRemoteFilesBridge : RemoteFilesBridge {
    override val isSupported: Boolean = true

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
