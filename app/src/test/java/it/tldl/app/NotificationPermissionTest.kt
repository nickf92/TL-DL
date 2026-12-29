package it.tldl.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationPermissionTest {

    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun `asks once`() {
        assertTrue(NotificationPermission.shouldAsk(app))

        NotificationPermission.markAsked(app)

        assertFalse(NotificationPermission.shouldAsk(app))
    }

    @Test
    fun `does not ask for what is already granted`() {
        shadowOf(app).grantPermissions(NotificationPermission.NAME)

        assertFalse(NotificationPermission.shouldAsk(app))
    }
}
