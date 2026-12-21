package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftStoreBoundedTest {

    @Test
    void anAttachmentAtTheLimitIsReadWhole() throws IOException {
        DraftStore.Bounded in = new DraftStore.Bounded(new ByteArrayInputStream(new byte[100]), 100);
        assertEquals(100, in.readAllBytes().length);
        assertFalse(in.exceeded);
    }

    @Test
    void oneByteOverTheLimitFailsTheRead() {
        DraftStore.Bounded in = new DraftStore.Bounded(new ByteArrayInputStream(new byte[101]), 100);
        assertThrows(IOException.class, in::readAllBytes);
        assertTrue(in.exceeded);
    }

    @Test
    void theNodeNameIsADigestOfFieldAndPosition() {
        String name = DraftStore.fileNodeName("passport", 0);
        assertTrue(name.matches("f[0-9a-f]{32}"));
        assertEquals(name, DraftStore.fileNodeName("passport", 0));
        assertNotEquals(name, DraftStore.fileNodeName("passport", 1));
        assertNotEquals(name, DraftStore.fileNodeName("passport0", 0));
    }
}
