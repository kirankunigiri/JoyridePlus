package inc.`fun`.joyride.skydive

import android.view.accessibility.AccessibilityWindowInfo.*
import org.junit.Assert.*
import org.junit.Test

class NavigationPolicyTest {
    @Test fun allowsAllWindowsForFullAccess() {
        assertTrue(navigationAllowed(TYPE_APPLICATION, "com.android.settings", null))
        assertTrue(navigationAllowed(TYPE_SYSTEM, "com.samsung.android.app.cocktailbarservice", null))
        assertTrue(navigationAllowed(TYPE_SYSTEM, "com.samsung.android.app.taskedge", null))
        assertTrue(navigationAllowed(TYPE_SYSTEM, "com.coloros.smartsidebar", null))
        assertTrue(navigationAllowed(TYPE_SYSTEM, "com.android.systemui", null))
        assertTrue(navigationAllowed(TYPE_APPLICATION, "com.google.android.permissioncontroller", null))
        assertTrue(navigationAllowed(TYPE_INPUT_METHOD, "com.samsung.android.honeyboard", null))
    }
}
