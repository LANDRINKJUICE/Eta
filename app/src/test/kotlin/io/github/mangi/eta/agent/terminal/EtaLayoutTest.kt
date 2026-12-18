package io.github.mangi.eta.agent.terminal

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EtaLayoutTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun missingVersionFileKeepsLegacyWorkspace() {
        val files = temporary.newFolder("legacy")
        val expected = TerminalPrivateStorage.workspace(files)

        assertEquals(EtaLayoutMode.LEGACY, EtaLayout.mode(files))
        assertEquals(expected, EtaLayout.workspaceHost(files))
    }

    @Test fun v2VersionFileSwitchesWorkspaceAndManagementRoots() {
        val files = temporary.newFolder("v2")
        File(files, "linux/workspace").mkdirs()
        EtaLayout.versionFile(files).writeText(EtaLayout.VERSION_V2)

        assertEquals(EtaLayoutMode.V2, EtaLayout.mode(files))
        assertEquals(File(files, "linux/workspace"), EtaLayout.workspaceHost(files))
        assertEquals(File(files, "linux/workspace/eta"), EtaLayout.etaRootHost(files))
        assertEquals(File(files, "linux/workspace/eta/tools/debian"), EtaLayout.toolsHost(files, LinuxDistribution.DEBIAN))
        assertEquals(File(files, "linux/workspace/eta/data"), EtaLayout.toolDataHost(files))
        assertEquals(File(files, "linux/workspace/eta/manifests"), EtaLayout.manifestsHost(files))
        assertEquals(File(files, "linux/workspace/eta/staging"), EtaLayout.stagingHost(files))
        assertEquals(File(files, "linux/workspace/eta/tmp"), EtaLayout.tmpHost(files))
        assertEquals(File(files, "linux/workspace/eta/logs"), EtaLayout.logsHost(files))
        assertEquals(File(files, "linux/workspace/eta/android"), EtaLayout.androidShareHost(files))
        assertEquals(File(files, "eta-runtime"), EtaLayout.runtimeHost(files))
    }

    @Test fun unknownVersionFileFallsBackToLegacy() {
        val files = temporary.newFolder("unknown")
        EtaLayout.versionFile(files).writeText("99")

        assertEquals(EtaLayoutMode.LEGACY, EtaLayout.mode(files))
        assertEquals(TerminalPrivateStorage.workspace(files), EtaLayout.workspaceHost(files))
    }

    @Test fun homeLayoutRequiresV2ToolAndHomeMarker() {
        val files = temporary.newFolder("home")
        File(files, "linux/workspace/eta/tools").mkdirs()
        File(files, "linux/workspace/eta/data/home").mkdirs()
        EtaLayout.versionFile(files).writeText(EtaLayout.VERSION_V2)
        EtaLayout.toolLayoutVersionFile(files).writeText(EtaLayout.VERSION_TOOL_V2)
        EtaLayout.homeLayoutVersionFile(files).writeText(EtaLayout.VERSION_HOME_V2)

        assertTrue(EtaLayout.homeLayoutReady(files))
        assertEquals(File(files, "linux/workspace/eta/data/home"), EtaLayout.homeHost(files))
    }

    @Test fun linuxToolPathsMatchV2Root() {
        assertEquals("/opt/eta/bin", EtaLayout.linuxToolBinPath(LinuxDistribution.DEBIAN))
        assertEquals("/opt/eta/opencode/1.0", EtaLayout.linuxToolPath(LinuxDistribution.ALPINE, "opencode/1.0"))
        assertEquals("/workspace/eta/data/dsh", EtaLayout.linuxDataPath("dsh"))
        assertEquals("/workspace/eta/logs/daemon", EtaLayout.V2_LINUX_DAEMON_PATH)
    }
}
