package com.himanshu.callguard.policy;

import com.himanshu.callguard.io.Json;
import com.himanshu.callguard.model.Models.Severity;
import com.himanshu.callguard.text.Normalizer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Reads and validates policy.json. Fails fast with a clear message if the file is wrong. */
public final class PolicyLoader {

    private PolicyLoader() {
    }

    private static final List<String> REQUIRED_LEXICONS = List.of(
            "botIdentity", "threat", "abuse", "debt", "identityQuestion", "affirm", "wrongParty",
            "negation", "postNegation", "clauseBreak", "stopRequest", "stopAck");

    /** The policy bundled inside the jar. */
    public static Policy loadDefault() {
        try (InputStream in = PolicyLoader.class.getResourceAsStream("/policy.json")) {
            if (in == null) throw new IllegalStateException("policy.json not found on the classpath");
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("cannot read bundled policy.json", e);
        }
    }

    public static Policy load(Path file) throws IOException {
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    public static Policy parse(String json) {
        Map<String, Object> root = asMap(Json.parse(json), "policy");
        Map<String, Object> window = asMap(root.get("callWindow"), "callWindow");
        Map<String, Object> th = asMap(root.get("thresholds"), "thresholds");

        LocalTime start = LocalTime.parse(str(window, "start"));
        LocalTime end = LocalTime.parse(str(window, "end"));
        if (!start.isBefore(end)) throw new IllegalArgumentException("callWindow.start must be before callWindow.end");
        ZoneId zone = ZoneId.of(str(window, "zoneForUtcTimestamps"));

        double modelFlag = prob(th, "modelFlag");
        double modelReview = prob(th, "modelReview");
        if (modelReview > modelFlag) throw new IllegalArgumentException("thresholds.modelReview must be <= modelFlag");
        double asrReview = prob(th, "asrReview");
        double tolerance = num(th, "amountTolerancePct");
        if (tolerance < 0 || tolerance > 50) throw new IllegalArgumentException("amountTolerancePct must be 0..50");

        int within = (int) num(root, "disclosureWithinBotTurns");
        if (within < 1) throw new IllegalArgumentException("disclosureWithinBotTurns must be >= 1");

        Map<String, Object> rulesJson = asMap(root.get("rules"), "rules");
        Map<String, Policy.RuleSpec> rules = new LinkedHashMap<>();
        for (String id : Policy.RULE_IDS) {
            Map<String, Object> r = asMap(rulesJson.get(id), "rules." + id);
            Severity sev;
            try {
                sev = Severity.valueOf(str(r, "severity"));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("rules." + id + ".severity must be LOW, MEDIUM, HIGH or CRITICAL");
            }
            rules.put(id, new Policy.RuleSpec(id, str(r, "title"), sev, str(r, "reference")));
        }

        Map<String, Object> lexJson = asMap(root.get("lexicon"), "lexicon");
        Map<String, List<String>> lexicon = new LinkedHashMap<>();
        for (String name : REQUIRED_LEXICONS) {
            Object v = lexJson.get(name);
            if (!(v instanceof List<?> list) || list.isEmpty()) {
                throw new IllegalArgumentException("lexicon." + name + " must be a non-empty list");
            }
            LinkedHashSet<String> phrases = new LinkedHashSet<>();
            for (Object p : (List<Object>) list) {
                if (!(p instanceof String s)) throw new IllegalArgumentException("lexicon." + name + " must hold strings");
                String n = Normalizer.normalize(s);
                if (!n.isEmpty()) phrases.add(n);
            }
            lexicon.put(name, List.copyOf(new ArrayList<>(phrases)));
        }

        return new Policy(String.valueOf(root.getOrDefault("version", "unversioned")), start, end, zone,
                modelFlag, modelReview, asrReview, tolerance, within, Map.copyOf(rules), Map.copyOf(lexicon));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o, String where) {
        if (!(o instanceof Map)) throw new IllegalArgumentException(where + " must be a JSON object");
        return (Map<String, Object>) o;
    }

    private static String str(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (!(v instanceof String s) || s.isBlank()) throw new IllegalArgumentException("'" + key + "' must be a non-empty string");
        return s;
    }

    private static double num(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (!(v instanceof Number n)) throw new IllegalArgumentException("'" + key + "' must be a number");
        return n.doubleValue();
    }

    private static double prob(Map<String, Object> m, String key) {
        double d = num(m, key);
        if (d < 0 || d > 1) throw new IllegalArgumentException("'" + key + "' must be between 0 and 1");
        return d;
    }
}
