package org.jahia.modules.formidable.drafts;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftFilterTest {

    private static final Set<String> ALLOWED = Set.of("name", "email", "topics", "plan");
    private static final DraftSettings SETTINGS = DraftSettings.DEFAULTS;

    private static DraftFilter.Verdict apply(String json) {
        return DraftFilter.apply(new JSONObject(json), ALLOWED, SETTINGS);
    }

    @Test
    void keepsDeclaredStringsAndLists() {
        DraftFilter.Verdict verdict = apply("{\"name\":\"Ada\",\"topics\":[\"a\",\"b\"]}");
        assertTrue(verdict.isAccepted());
        assertEquals("Ada", verdict.values().getString("name"));
        assertEquals(2, verdict.values().getJSONArray("topics").length());
    }

    @Test
    void dropsEmptyAnswers() {
        DraftFilter.Verdict verdict = apply("{\"name\":\"\",\"topics\":[],\"plan\":\"pro\"}");
        assertTrue(verdict.isAccepted());
        assertEquals(Set.of("plan"), verdict.values().keySet());
    }

    @Test
    void refusesAFieldTheFormDoesNotDeclare() {
        DraftFilter.Verdict verdict = apply("{\"name\":\"Ada\",\"password\":\"x\"}");
        assertFalse(verdict.isAccepted());
        assertEquals(400, verdict.status());
    }

    @Test
    void refusesNonStringAnswers() {
        assertEquals(400, apply("{\"name\":12}").status());
        assertEquals(400, apply("{\"name\":null}").status());
        assertEquals(400, apply("{\"name\":{\"a\":1}}").status());
        assertEquals(400, apply("{\"topics\":[1]}").status());
    }

    @Test
    void refusesWhenValuesIsNotAnObject() {
        assertEquals(400, DraftFilter.apply("text", ALLOWED, SETTINGS).status());
        assertEquals(400, DraftFilter.apply(null, ALLOWED, SETTINGS).status());
    }

    @Test
    void refusesAnAnswerLongerThanTheCap() {
        DraftSettings small = new DraftSettings(30, 360, 65536, 5, 300, 5000, 30, 60, 20, 5, 3, 3, "", 10, 10485760);
        DraftFilter.Verdict verdict = DraftFilter.apply(new JSONObject("{\"name\":\"123456\"}"), ALLOWED, small);
        assertEquals(413, verdict.status());
        assertTrue(DraftFilter.apply(new JSONObject("{\"name\":\"12345\"}"), ALLOWED, small).isAccepted());
    }

    @Test
    void refusesTooManyAnswers() {
        DraftSettings two = new DraftSettings(30, 360, 65536, 100, 1, 5000, 30, 60, 20, 5, 3, 3, "", 10, 10485760);
        assertEquals(413, DraftFilter.apply(new JSONObject("{\"name\":\"a\",\"email\":\"b\"}"), ALLOWED, two).status());
    }

    @Test
    void refusesADraftOverTheByteCap() {
        DraftSettings tiny = new DraftSettings(30, 360, 1024, 10000, 300, 5000, 30, 60, 20, 5, 3, 3, "", 10, 10485760);
        String big = "x".repeat(900);
        JSONObject two = new JSONObject().put("name", big).put("email", big);
        DraftFilter.Verdict verdict = DraftFilter.apply(two, ALLOWED, tiny);
        assertEquals(413, verdict.status());
        assertTrue(DraftFilter.apply(new JSONObject().put("name", big), ALLOWED, tiny).isAccepted());
    }

    @Test
    void countsBytesNotCharacters() {
        DraftSettings tiny = new DraftSettings(30, 360, 1024, 10000, 300, 5000, 30, 60, 20, 5, 3, 3, "", 10, 10485760);
        // 400 three-byte characters are 1200 bytes
        String accents = "€".repeat(400);
        assertEquals(413, DraftFilter.apply(new JSONObject().put("name", accents), ALLOWED, tiny).status());
    }

    @Test
    void refusesAMultipleAnswerWithTooManyChoices() {
        StringBuilder list = new StringBuilder("{\"topics\":[");
        for (int i = 0; i <= DraftFilter.MAX_CHOICES; i++) {
            list.append(i == 0 ? "" : ",").append("\"v\"");
        }
        assertEquals(413, apply(list.append("]}").toString()).status());
    }
}
