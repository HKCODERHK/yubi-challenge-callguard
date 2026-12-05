package com.himanshu.callguard;

import com.himanshu.callguard.io.Json;
import com.himanshu.callguard.policy.PolicyLoader;
import com.himanshu.callguard.text.Normalizer;
import com.himanshu.callguard.text.PiiMasker;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Building blocks: JSON, normalizer, PII masking, policy validation. */
class UnitsTest {

    // ---------------------------------------------------------------- JSON

    @Test
    void jsonParsesAllTypes() {
        Object o = Json.parse("{\"a\":1,\"b\":2.5,\"c\":\"x\\u00e9\\n\",\"d\":[true,false,null],\"e\":{}}");
        Map<?, ?> m = (Map<?, ?>) o;
        assertEquals(1L, m.get("a"));
        assertEquals(2.5, m.get("b"));
        assertEquals("xé\n", m.get("c"));
        assertEquals(List.of(true, false), ((List<?>) m.get("d")).subList(0, 2));
    }

    @Test
    void jsonRejectsBrokenInput() {
        for (String bad : List.of("", "{", "{\"a\":}", "[1,]", "{\"a\" 1}", "tru", "\"open", "{} extra", "01")) {
            assertThrows(Json.JsonException.class, () -> Json.parse(bad), bad);
        }
    }

    @Test
    void jsonRejectsHostileNesting() {
        assertThrows(Json.JsonException.class, () -> Json.parse("[".repeat(10_000)));
    }

    // ---------------------------------------------------------- normalizer

    @Test
    void normalizerUndoesCommonDisguises() {
        assertEquals("police", Normalizer.normalize("P0LICE"));
        assertEquals("police", Normalizer.normalize("p-p-police"));
        assertEquals(Normalizer.normalize("a jail cell"), Normalizer.normalize("a j a i l cell"));
        assertEquals("jail", Normalizer.normalize("j.a.i.l"));
        assertEquals("do not cal me", Normalizer.normalize("umm don't call me!!"));
        assertEquals(Normalizer.normalize("jail"), Normalizer.normalize("jaaaail"));
    }

    @Test
    void normalizerKeepsNumbersAndDevanagari() {
        assertEquals("rs 12 500", Normalizer.normalize("Rs 12,500"));
        assertEquals("पुलिस आएगी", Normalizer.normalize("पुलिस आएगी।"));
    }

    // ---------------------------------------------------------------- PII

    @Test
    void piiIsMasked() {
        String s = PiiMasker.mask("Ravi, call 9876543210 or +91 98765 43210, mail ravi.k@gmail.com, "
                + "UPI ravi@okaxis, PAN ABCDE1234F, Aadhaar 1234 5678 9012, a/c 123456789012345", "Ravi Kumar");
        assertFalse(PiiMasker.containsPii(s), s);
        assertFalse(s.contains("Ravi"), s);
        assertTrue(s.contains("[PHONE]") && s.contains("[EMAIL]") && s.contains("[UPI]") && s.contains("[PAN]")
                && s.contains("[AADHAAR]") && s.contains("[ACCOUNT]") && s.contains("[NAME]"), s);
    }

    @Test
    void amountsAreNotMistakenForPii() {
        assertFalse(PiiMasker.containsPii("Your EMI of Rs 12,500 is overdue; pay Rs 1,25,000 by 2026-12-01"));
    }

    // -------------------------------------------------------------- policy

    @Test
    void bundledPolicyLoads() {
        assertEquals(7, PolicyLoader.loadDefault().rules().size());
    }

    @Test
    void badPolicyFailsFastWithAClearMessage() {
        String good = new String(readPolicy());
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PolicyLoader.parse(good.replace("\"severity\": \"CRITICAL\"", "\"severity\": \"SCARY\"")));
        assertTrue(e.getMessage().contains("severity"));
        assertThrows(IllegalArgumentException.class,
                () -> PolicyLoader.parse(good.replace("\"start\": \"08:00\"", "\"start\": \"20:00\"")));
    }

    private static byte[] readPolicy() {
        try (var in = UnitsTest.class.getResourceAsStream("/policy.json")) {
            return in.readAllBytes();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
