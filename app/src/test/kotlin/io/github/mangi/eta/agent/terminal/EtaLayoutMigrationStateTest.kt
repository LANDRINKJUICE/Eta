package io.github.mangi.eta.agent.terminal

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EtaLayoutMigrationStateTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun filesDir(): File = temporary.newFolder("files")

    @Test fun pendingStepsFollowWorkspaceThenToolThenHome() {
        val files = filesDir()
        var state = EtaLayoutMigrationStateReader.read(files)
        assertFalse(state.done)
        assertEquals(EtaMigrationStep.WORKSPACE, state.pendingStep)

        File(files, "linux/workspace").mkdirs()
        EtaLayout.versionFile(files).writeText(EtaLayout.VERSION_V2)
        state = EtaLayoutMigrationStateReader.read(files)
        assertEquals(EtaMigrationStep.TOOL_ROOT, state.pendingStep)

        File(files, "linux/workspace/eta/tools").mkdirs()
        EtaLayout.toolLayoutVersionFile(files).writeText(EtaLayout.VERSION_TOOL_V2)
        state = EtaLayoutMigrationStateReader.read(files)
        assertEquals(EtaMigrationStep.HOME, state.pendingStep)

        File(files, "linux/workspace/eta/data/home").mkdirs()
        EtaLayout.homeLayoutVersionFile(files).writeText(EtaLayout.VERSION_HOME_V2)
        state = EtaLayoutMigrationStateReader.read(files)
        assertTrue(state.done)
        assertEquals(null, state.pendingStep)
    }

    @Test fun lastResultReadsMarkerFromLastLogLine() {
        val files = filesDir()
        File(files, "eta-layout-migration.log").writeText(
            "1 exit=0 marker=COPIED error=none stderr=\n" +
                "2 exit=0 marker=TOOL:IN_USE error=none stderr=\n",
        )

        assertEquals("TOOL:IN_USE", EtaLayoutMigrationStateReader.lastResult(files))
    }

    @Test fun missingLogYieldsEmptyLastResult() {
        assertEquals("", EtaLayoutMigrationStateReader.lastResult(filesDir()))
    }

    @Test fun homeReadyFlagLivesInsideHome() {
        val expected = File(temporary.root, "files/linux/workspace/eta/data/home/.eta-home-ready")
        assertEquals(expected, EtaLayout.homeReadyFlag(temporary.newFolder("files")))
    }
}
