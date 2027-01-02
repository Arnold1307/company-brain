package dev.openbrain.platform;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds credentials in text so they are neither indexed nor logged. Hits never overlap. */
public final class SecretScanner {

    public static final String REDACTED = "[REDACTED]";

    private record Rule(String type, Pattern pattern) {}

    private static final List<Rule> RULES = List.of(
            new Rule("private-key", Pattern.compile(
                    "-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?(?:-----END [A-Z ]*PRIVATE KEY-----|$)")),
            // the optional tail is the routable format: <payload>.<2 chars>.<9 chars>
            new Rule("gitlab-pat", Pattern.compile("glpat-[A-Za-z0-9_-]{20,}(?:\\.[0-9a-z]{2}\\.[0-9a-z]{9})?")),
            new Rule("gitlab-token", Pattern.compile(
                    "\\bgl(?:dt|rt|cbt|ptt|ft|soat|agent|oas|imt)-[A-Za-z0-9_-]{20,}(?:\\.[0-9a-z]{2}\\.[0-9a-z]{9})?")),
            new Rule("github-token", Pattern.compile(
                    "\\b(?:gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{22,})")),
            new Rule("ai-api-key", Pattern.compile(
                    "\\bsk-(?:(?:ant|or|proj|svcacct|admin)-[A-Za-z0-9_-]{20,}|[A-Za-z0-9]{32,})")),
            new Rule("google-api-key", Pattern.compile("\\bAIza[0-9A-Za-z_-]{35}")),
            new Rule("slack-token", Pattern.compile("\\bxox[abeoprs]-[A-Za-z0-9-]{10,}")),
            new Rule("jwt", Pattern.compile(
                    "\\beyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}")),
            new Rule("aws-access-key", Pattern.compile("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b")),
            new Rule("bearer-token", Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{16,}")));

    public List<SecretHit> scan(String text) {
        List<SecretHit> all = new ArrayList<>();
        for (Rule rule : RULES) {
            Matcher m = rule.pattern().matcher(text);
            while (m.find()) {
                all.add(new SecretHit(rule.type(), m.start(), m.end()));
            }
        }
        all.sort(Comparator.comparingInt(SecretHit::start).thenComparing(Comparator.comparingInt(SecretHit::end).reversed()));
        List<SecretHit> result = new ArrayList<>();
        int lastEnd = -1;
        for (SecretHit hit : all) {
            if (hit.start() >= lastEnd) {
                result.add(hit);
                lastEnd = hit.end();
            }
        }
        return result;
    }

    public String mask(String text) {
        StringBuilder out = new StringBuilder();
        int pos = 0;
        for (SecretHit hit : scan(text)) {
            out.append(text, pos, hit.start()).append(REDACTED);
            pos = hit.end();
        }
        return out.append(text, pos, text.length()).toString();
    }
}
