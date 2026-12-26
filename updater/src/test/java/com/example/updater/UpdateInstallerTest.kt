package com.example.updater

import android.content.Intent
import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateInstallerTest {
    @Test
    fun asksTheUserToConfirm() {
        val question = Intent()
        assertEquals(
            InstallStatus.ToConfirm(question),
            UpdateInstaller.installStatus(PackageInstaller.STATUS_PENDING_USER_ACTION, question)
        )
    }

    @Test
    fun triesAgainWithoutTheProfileUnlessTheUserSaidNo() {
        fun status(status: Int) = UpdateInstaller.installStatus(status, question = null)

        assertEquals(InstallStatus.Installed, status(PackageInstaller.STATUS_SUCCESS))
        assertEquals(InstallStatus.Cancelled, status(PackageInstaller.STATUS_FAILURE_ABORTED))
        // What a profile that Android can't read ends with
        assertEquals(InstallStatus.Refused, status(PackageInstaller.STATUS_FAILURE_INVALID))
        assertEquals(InstallStatus.Refused, status(PackageInstaller.STATUS_FAILURE))
        assertEquals(InstallStatus.Refused, status(PackageInstaller.STATUS_PENDING_USER_ACTION))
    }
}
