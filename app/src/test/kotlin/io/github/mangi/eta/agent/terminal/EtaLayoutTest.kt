package io.github.mangi.eta.agent.terminal

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EtaLayoutTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun workspaceAndManagementRootsLiveUnderAppFiles() {
        val files = temporary.newFolder("files")

        assertEquals(File(files, "linux/workspace"), EtaLayout.workspaceHost(files))
        assertEquals(File(files, "linux/workspace/eta"), EtaLayout.etaRootHost(files))
        assertEquals(File(files, "linux/workspace/eta/tools/debian"), EtaLayout.toolsHost(files, LinuxDistribution.DEBIAN))
        assertEquals(File(files, "linux/workspace/eta/data/home"), EtaLayout.homeHost(files))
        assertEquals(File(files, "linux/workspace/eta/tmp"), EtaLayout.tmpHost(files))
        assertEquals("/android", EtaLayout.LINUX_ANDROID_SHARE_PATH)
        assertEquals(File(files, "eta-runtime"), EtaLayout.runtimeHost(files))
    }

    @Test fun ensureDirectoriesCreatesEveryBindTarget() {
        val files = temporary.newFolder("fresh")

        assertTrue(EtaLayout.ensureDirectories(files))
        listOf(
            "linux/workspace",
            "linux/workspace/eta/tools",
            "linux/workspace/eta/data/home",
            "linux/workspace/eta/manifests",
            "linux/workspace/eta/staging",
            "linux/workspace/eta/tmp",
            "linux/workspace/eta/logs",
            "eta-runtime",
        ).forEach { relative -> assertTrue("missing $relative", File(files, relative).isDirectory) }
    }

    @Test fun linuxToolPathsMatchToolRoot() {
        assertEquals("/opt/eta/opencode/1.0", EtaLayout.linuxToolPath(LinuxDistribution.ALPINE, "opencode/1.0"))
        assertEquals("/workspace/eta/logs/daemon", EtaLayout.V2_LINUX_DAEMON_PATH)
    }
}
