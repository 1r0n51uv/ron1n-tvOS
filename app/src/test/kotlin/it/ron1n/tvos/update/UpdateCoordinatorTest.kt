package it.ron1n.tvos.update

import android.content.pm.PackageInstaller
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateCoordinatorTest {
    private val r = Release("9.9.9", "https://x/a.apk", "")
    private val installing = UpdateUi.Installing(r)

    @Test fun `annullata si ripropone, fallita si dice`() {
        assertEquals(UpdateUi.Available(r), UpdateCoordinator.afterFailure(installing, PackageInstaller.STATUS_FAILURE_ABORTED))
        assertEquals(UpdateUi.Failed(r), UpdateCoordinator.afterFailure(installing, PackageInstaller.STATUS_FAILURE_STORAGE))
    }

    @Test fun `un esito in ritardo non riapre la barra chiusa`() {
        assertEquals(UpdateUi.None, UpdateCoordinator.afterFailure(UpdateUi.None, PackageInstaller.STATUS_FAILURE))
    }
}
