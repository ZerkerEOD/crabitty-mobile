package io.zerkersec.crabitty.ui.app

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The editor flags of secret fields (short code, pairing link, relay and sync URLs). */
class PrivateEditorTest {
    @Test
    fun keyboardsDoNotLearnFromSecretFields() {
        val ime = PrivateEditor.imeOptions(EditorInfo.IME_ACTION_DONE)
        assertTrue(ime and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
        assertEquals(EditorInfo.IME_ACTION_DONE, ime and EditorInfo.IME_MASK_ACTION)
    }

    @Test
    fun textFieldsGetNoSuggestions() {
        val url = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI or EditorInfo.TYPE_TEXT_FLAG_AUTO_CORRECT
        val out = PrivateEditor.inputType(url)
        assertTrue(out and EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0)
        assertEquals(0, out and EditorInfo.TYPE_TEXT_FLAG_AUTO_CORRECT)
        assertEquals(EditorInfo.TYPE_TEXT_VARIATION_URI, out and EditorInfo.TYPE_MASK_VARIATION)
        // Numbers and other classes are left alone.
        assertEquals(EditorInfo.TYPE_CLASS_NUMBER, PrivateEditor.inputType(EditorInfo.TYPE_CLASS_NUMBER))
    }
}
