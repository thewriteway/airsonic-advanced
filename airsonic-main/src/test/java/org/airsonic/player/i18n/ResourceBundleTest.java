package org.airsonic.player.i18n;

import org.junit.jupiter.api.Test;

import java.util.ResourceBundle;
import java.util.ResourceBundle.Control;

import static java.util.Locale.ENGLISH;
import static java.util.Locale.ROOT;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourceBundleTest {

    private static final String NAME = "org.airsonic.player.i18n.ResourceBundle";

    /** The other languages take the texts they don't have from ResourceBundle.properties, not from the English file. */
    @Test
    void englishTextsAreTheFallbackOfOtherLanguages() {
        Control control = Control.getNoFallbackControl(Control.FORMAT_PROPERTIES);
        ResourceBundle fallback = ResourceBundle.getBundle(NAME, ROOT, control);
        ResourceBundle english = ResourceBundle.getBundle(NAME, ENGLISH, control);

        assertEquals(ENGLISH, english.getLocale());
        for (String key : english.keySet()) {
            assertEquals(english.getString(key), fallback.containsKey(key) ? fallback.getString(key) : null,
                    key + " in ResourceBundle.properties");
        }
    }
}
