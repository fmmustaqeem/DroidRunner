package io.github.m96chan.droidrunner.runner

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunnerCommandTest {

    private val nativeDir = "/data/app/io.github.m96chan.droidrunner-1/lib/arm64"
    private val cacheTmp = "/data/user/0/io.github.m96chan.droidrunner/cache/proot-tmp"
    private val runtimeDir = File("/data/user/0/io.github.m96chan.droidrunner/files/runner-runtime")

    private fun invocation(command: List<String> = listOf("/home/runner/run.sh")) =
        RunnerCommand.prootCommand(nativeDir, cacheTmp, runtimeDir, command)

    private fun List<String>.hasRun(vararg run: String): Boolean =
        windowed(run.size).any { it == run.toList() }

    @Test fun prootIsRunFromTheNativeLibraryDirectory() {
        assertEquals("$nativeDir/libproot.so", invocation().command().first())
    }

    @Test fun theLoadersAreNamedInProotsOwnEnvironment() {
        val env = invocation().environment()
        assertEquals("$nativeDir/libproot-loader.so", env["PROOT_LOADER"])
        assertEquals("$nativeDir/libproot-loader32.so", env["PROOT_LOADER_32"])
    }

    @Test fun prootScratchSpaceStaysInsideTheAppCache() {
        assertEquals(cacheTmp, invocation().environment()["PROOT_TMP_DIR"])
    }

    @Test fun theGuestIsAllowedToRunAsTheRootProotPretendsItIs() {
        val command = invocation().command()
        assertTrue("proot must fake uid 0", command.contains("-0"))
        assertTrue("the runner refuses to start as root without this", command.contains("RUNNER_ALLOW_RUNASROOT=1"))
    }

    @Test fun prootEmulatesHardLinksForAndroidFilesystems() {
        // Android SELinux can deny link(2) in app-private storage. PRoot's
        // link2symlink extension emulates hard links as symlinks. dpkg uses
        // link(2) while creating status-old, so this may unblock recovery.
        assertTrue(
            "hard-link emulation must be enabled for dpkg on Android",
            invocation().command().contains("--link2symlink"),
        )
    }

    @Test fun dotNetsHeapIsCappedSoItsGcCanStart() {
        assertTrue(
            "without a heap cap the runner dies at startup with 0x8007000E",
            invocation().command().contains("DOTNET_GCHeapHardLimit=0x30000000"),
        )
    }

    @Test fun theGuestGetsTheKernelInterfacesItNeeds() {
        val command = invocation().command()
        assertTrue(command.hasRun("-b", "/dev"))
        assertTrue(command.hasRun("-b", "/proc"))
        assertTrue(command.hasRun("-b", "/sys"))
    }

    @Test fun theRunnerHomeIsMountedFromTheDownloadedRuntime() {
        val command = invocation().command()
        assertTrue(command.hasRun("-r", "${runtimeDir.absolutePath}/rootfs"))
        assertTrue(command.hasRun("-b", "${runtimeDir.absolutePath}/home:/home"))
        assertTrue(command.hasRun("-w", "/home/runner"))
    }

    @Test fun theGuestDiesWithTheAppThatStartedIt() {
        assertTrue(invocation().command().contains("--kill-on-exit"))
    }

    @Test fun theRunnerVariablesAreAssignedForTheGuestCommand() {
        val command = invocation().command()
        val env = command.indexOf("/usr/bin/env")
        val script = command.indexOf("/home/runner/run.sh")
        assertTrue("the guest command runs through env(1)", env in 0 until script)
        assertEquals("the command being run stays last", command.size - 1, script)
        listOf(
            "HOME=/home/runner",
            "LANG=C.UTF-8",
            "TMPDIR=/tmp",
            "RUNNER_ALLOW_RUNASROOT=1",
            "DOTNET_GCHeapHardLimit=0x30000000",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
        ).forEach {
            assertTrue("$it must be assigned inside the guest", command.indexOf(it) > env)
            assertTrue("$it must be assigned before the command", command.indexOf(it) < script)
        }
        assertTrue(
            "PROOT_* stay on the host: proot reads them, the guest does not",
            command.none { it.startsWith("PROOT_") },
        )
    }

    @Test fun everyProotOptionComesBeforeTheGuestCommand() {
        val command = invocation(listOf("/home/runner/config.sh", "--unattended")).command()
        val env = command.indexOf("/usr/bin/env")
        listOf("--kill-on-exit", "--link2symlink", "-0", "-r", "-b", "-w").forEach {
            assertTrue("$it is a proot option", command.indexOf(it) in 0 until env)
        }
        assertEquals(
            "the caller's command is passed through unchanged, and last",
            listOf("/home/runner/config.sh", "--unattended"),
            command.takeLast(2),
        )
    }

    @Test fun theWholeInvocationIsWhatTheDeviceWasDebuggedWith() {
        assertEquals(
            listOf(
                "$nativeDir/libproot.so",
                "--kill-on-exit", "--link2symlink", "-0",
                "-r", "${runtimeDir.absolutePath}/rootfs",
                "-b", "/dev", "-b", "/proc", "-b", "/sys",
                "-b", "${runtimeDir.absolutePath}/home:/home",
                "-w", "/home/runner",
                "/usr/bin/env",
                "HOME=/home/runner",
                "LANG=C.UTF-8",
                "TMPDIR=/tmp",
                "RUNNER_ALLOW_RUNASROOT=1",
                "DOTNET_GCHeapHardLimit=0x30000000",
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
                "/home/runner/run.sh",
            ),
            invocation().command(),
        )
    }
}
