package team.pharos.interop

data class PharosSuiteApp(
    val id: String,
    val displayName: String,
    val packageId: String,
    val deepLinkScheme: String
) {
    fun deepLinkUri(path: String = ""): String {
        val cleanPath = path.trimStart('/')
        return "$deepLinkScheme://$cleanPath"
    }
}

object PharosSuiteApps {
    val SUITE = PharosSuiteApp(
        id = "suite",
        displayName = "Pharos Suite",
        packageId = "team.pharos.suite",
        deepLinkScheme = "pharos-suite"
    )

    val CONTACTS = PharosSuiteApp(
        id = "contacts",
        displayName = "Pharos Contacts",
        packageId = "team.pharos.contacts",
        deepLinkScheme = "pharos-contacts"
    )

    val DIALER = PharosSuiteApp(
        id = "dialer",
        displayName = "Pharos Dialer",
        packageId = "team.pharos.dialer",
        deepLinkScheme = "pharos-dialer"
    )

    val CALENDAR = PharosSuiteApp(
        id = "calendar",
        displayName = "Pharos Calendar",
        packageId = "team.pharos.calendar",
        deepLinkScheme = "pharos-calendar"
    )

    val NOTES = PharosSuiteApp(
        id = "notes",
        displayName = "Pharos Notes",
        packageId = "team.pharos.notes",
        deepLinkScheme = "pharos-notes"
    )

    val CLOCK = PharosSuiteApp(
        id = "clock",
        displayName = "Pharos Clock",
        packageId = "team.pharos.clock",
        deepLinkScheme = "pharos-clock"
    )

    val FILES = PharosSuiteApp(
        id = "files",
        displayName = "Pharos Files",
        packageId = "team.pharos.files",
        deepLinkScheme = "pharos-files"
    )

    val MESSAGES = PharosSuiteApp(
        id = "messages",
        displayName = "Pharos Messages",
        packageId = "team.pharos.messages",
        deepLinkScheme = "pharos-messages"
    )

    val hub: PharosSuiteApp = SUITE

    val all: List<PharosSuiteApp> = listOf(
        CONTACTS,
        DIALER,
        CALENDAR,
        NOTES,
        CLOCK,
        FILES,
        MESSAGES
    )

    val allWithHub: List<PharosSuiteApp> = listOf(SUITE) + all

    fun byId(id: String?): PharosSuiteApp? =
        if (id.isNullOrEmpty()) null else all.firstOrNull { it.id == id }

    fun byPackageId(packageId: String?): PharosSuiteApp? =
        if (packageId.isNullOrEmpty()) null else all.firstOrNull { it.packageId == packageId }

    fun byIdWithHub(id: String?): PharosSuiteApp? =
        if (id.isNullOrEmpty()) null else allWithHub.firstOrNull { it.id == id }

    fun byPackageIdWithHub(packageId: String?): PharosSuiteApp? =
        if (packageId.isNullOrEmpty()) null else allWithHub.firstOrNull { it.packageId == packageId }

    fun byScheme(scheme: String?): PharosSuiteApp? =
        if (scheme.isNullOrEmpty()) null else allWithHub.firstOrNull { it.deepLinkScheme == scheme }
}
