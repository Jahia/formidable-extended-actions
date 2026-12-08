package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormFieldsTest {

    @Test
    void aPlainFieldIsKept() {
        assertTrue(FormFields.isDraftable(true, false, false, false, false));
    }

    @Test
    void neverAPasswordOrAnySensitiveField() {
        assertFalse(FormFields.isDraftable(true, false, true, false, false));
    }

    @Test
    void neverAFile() {
        assertFalse(FormFields.isDraftable(true, false, false, true, false));
    }

    @Test
    void neverAButtonOrAFieldset() {
        assertFalse(FormFields.isDraftable(true, true, false, false, false));
    }

    @Test
    void neverAHiddenInput() {
        assertFalse(FormFields.isDraftable(true, false, false, false, true));
    }

    @Test
    void neverWhatIsNotAFormElement() {
        assertFalse(FormFields.isDraftable(false, false, false, false, false));
    }
}
