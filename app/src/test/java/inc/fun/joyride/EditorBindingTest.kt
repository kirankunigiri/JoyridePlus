package inc.`fun`.joyride.skydive

import android.text.InputType.*
import android.view.inputmethod.EditorInfo.*
import org.junit.Assert.*
import org.junit.Test

class EditorBindingTest {
    private val binding = SkydiveWindows.Binding(7, "example.mail")
    private val email = TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_EMAIL_ADDRESS or TYPE_TEXT_FLAG_NO_SUGGESTIONS

    @Test fun onlyTheBoundWindowAndAppCanUseTheConnection() {
        assertTrue(binding.matches(7, "example.mail", email))
        assertFalse(binding.matches(8, "example.mail", email))
        assertFalse(binding.matches(7, "other.app", email))
        assertFalse(binding.matches(7, null, email))
        assertFalse(SkydiveWindows.Binding(7, "").matches(7, "", email))
    }

    @Test fun allowsPasswordsNumbersAndPhonesWhileRejectingTypeNull() {
        for (variation in listOf(TYPE_TEXT_VARIATION_PASSWORD, TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_TEXT_VARIATION_WEB_PASSWORD)) {
            assertTrue(binding.matches(7, "example.mail", TYPE_CLASS_TEXT or variation or TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        }
        assertTrue(binding.matches(7, "example.mail", TYPE_CLASS_PHONE))
        assertTrue(binding.matches(7, "example.mail", TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(binding.matches(7, "example.mail", TYPE_NULL))
    }

    @Test fun restartingInputRetiresTheOldTargetEvenInTheSameWindow() {
        val target = SkydiveWindows.Target(7, "example.mail", null, null, binding)
        assertEquals(target, target.copy())
        assertNotEquals(target, target.copy(input = SkydiveWindows.Binding(7, "example.mail")))
        assertNotEquals(target, target.copy(input = null))
    }

    @Test fun navigateSupportsSubmitAndFieldActions() {
        assertEquals(IME_ACTION_NEXT, SkydiveEditor.navigation("Tab", IME_ACTION_NEXT))
        assertEquals(IME_ACTION_NEXT, SkydiveEditor.navigation("tab", IME_FLAG_NAVIGATE_NEXT or IME_ACTION_DONE))
        assertEquals(IME_ACTION_NEXT, SkydiveEditor.navigation("Return", IME_ACTION_NEXT))
        assertEquals(IME_ACTION_PREVIOUS, SkydiveEditor.navigation("Enter", IME_ACTION_PREVIOUS))
        assertEquals(IME_ACTION_SEARCH, SkydiveEditor.navigation("Enter", IME_ACTION_SEARCH))
        assertEquals(IME_ACTION_SEND, SkydiveEditor.navigation("Enter", IME_ACTION_SEND))
        assertEquals(IME_ACTION_GO, SkydiveEditor.navigation("Enter", IME_ACTION_GO))
        assertEquals(IME_ACTION_DONE, SkydiveEditor.navigation("Enter", IME_ACTION_DONE))
        assertNull(SkydiveEditor.navigation("Enter", IME_ACTION_NEXT or IME_FLAG_NO_ENTER_ACTION))
        assertNull(SkydiveEditor.navigation("ctrl+Tab", IME_ACTION_NEXT))
        assertNull(SkydiveEditor.navigation("Enter", IME_ACTION_NONE))
    }
}
