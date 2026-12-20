package dev.ichnion.common.net;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** robots.txt rules for one user agent, following RFC 9309: longest match wins and Allow wins ties. */
public final class RobotsRules {

    public static final RobotsRules ALLOW_ALL = new RobotsRules(List.of(), null);

    private record Rule(boolean allow, String path) {
    }

    private final List<Rule> rules;
    private final Duration crawlDelay;

    private RobotsRules(List<Rule> rules, Duration crawlDelay) {
        this.rules = rules;
        this.crawlDelay = crawlDelay;
    }

    public static RobotsRules parse(String body, String agentToken) {
        String agent = agentToken.toLowerCase(Locale.ROOT);
        List<Rule> specific = new ArrayList<>();
        List<Rule> wildcard = new ArrayList<>();
        Duration specificDelay = null;
        Duration wildcardDelay = null;
        boolean specificSeen = false;
        boolean inSpecific = false;
        boolean inWildcard = false;
        boolean readingAgents = false;

        for (String raw : body.split("\\R")) {
            int hash = raw.indexOf('#');
            String line = (hash >= 0 ? raw.substring(0, hash) : raw).strip();
            int colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String key = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).strip();
            switch (key) {
                case "user-agent" -> {
                    if (!readingAgents) {
                        inSpecific = false;
                        inWildcard = false;
                    }
                    readingAgents = true;
                    if (value.equals("*")) {
                        inWildcard = true;
                    } else if (value.equalsIgnoreCase(agent)) {
                        inSpecific = true;
                        specificSeen = true;
                    }
                }
                case "allow", "disallow" -> {
                    readingAgents = false;
                    if (!value.isEmpty()) {
                        Rule rule = new Rule(key.equals("allow"), value);
                        if (inSpecific) {
                            specific.add(rule);
                        }
                        if (inWildcard) {
                            wildcard.add(rule);
                        }
                    }
                }
                case "crawl-delay" -> {
                    readingAgents = false;
                    Duration delay = parseDelay(value);
                    specificDelay = inSpecific ? delay : specificDelay;
                    wildcardDelay = inWildcard ? delay : wildcardDelay;
                }
                default -> {
                    // Sitemap and extensions do not affect access.
                }
            }
        }
        return specificSeen ? new RobotsRules(specific, specificDelay) : new RobotsRules(wildcard, wildcardDelay);
    }

    public boolean allows(String pathAndQuery) {
        Rule best = null;
        for (Rule rule : rules) {
            int length = rule.path.length();
            boolean better = best == null || length > best.path.length()
                    || (length == best.path.length() && rule.allow);
            if (better && matches(rule.path, pathAndQuery)) {
                best = rule;
            }
        }
        return best == null || best.allow;
    }

    public Duration crawlDelay() {
        return crawlDelay;
    }

    /** Greedy wildcard match in linear passes. A regex here would let a site stall the worker by backtracking. */
    private static boolean matches(String pattern, String path) {
        boolean anchored = pattern.endsWith("$");
        String[] parts = (anchored ? pattern.substring(0, pattern.length() - 1) : pattern).split("\\*", -1);
        if (!path.startsWith(parts[0])) {
            return false;
        }
        int at = parts[0].length();
        for (int i = 1; i < parts.length; i++) {
            if (anchored && i == parts.length - 1) {
                return path.length() - parts[i].length() >= at && path.endsWith(parts[i]);
            }
            int found = path.indexOf(parts[i], at);
            if (found < 0) {
                return false;
            }
            at = found + parts[i].length();
        }
        return !anchored || at == path.length();
    }

    private static Duration parseDelay(String value) {
        try {
            double seconds = Double.parseDouble(value);
            return seconds > 0 && seconds < 86_400 ? Duration.ofMillis((long) (seconds * 1000)) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
