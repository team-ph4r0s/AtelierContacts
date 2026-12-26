package team.pharos.files.remote

object RemoteClientFactory {
    fun create(
        profile: RemoteProfile,
        secret: RemoteSecret?,
        sshKeyManager: SshKeyManager,
        tofuStore: TofuHostKeyStore,
        auditAdapter: RemoteAuditAdapter
    ): RemoteStorageClient {
        return when (profile.protocol) {
            RemoteProtocol.SFTP -> SftpClient(profile, secret, sshKeyManager, tofuStore, auditAdapter)
            RemoteProtocol.FTPS_EXPLICIT,
            RemoteProtocol.FTPS_IMPLICIT,
            RemoteProtocol.FTP -> FtpClient(profile, secret, auditAdapter)
            RemoteProtocol.WEBDAV -> WebDavRemoteClient(profile, secret, auditAdapter)
            RemoteProtocol.SMB -> SmbClient(profile, secret, auditAdapter)
        }
    }
}
