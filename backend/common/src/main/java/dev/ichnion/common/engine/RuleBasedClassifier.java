package dev.ichnion.common.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Deterministic classification. The first matching rule wins for each changed line, most specific first. */
public final class RuleBasedClassifier implements ChangeClassifier {

    private static final String AMOUNT = "\\d[\\d,]*(?:\\.\\d+)?";
    private static final Pattern PRICE = Pattern.compile("(?i)(?:[$€£₹¥]|\\b(?:USD|EUR|GBP|INR|AUD|CAD|Rs\\.?))\\s?" + AMOUNT
            + "(?:\\s?(?:LPA|lakhs?|k|m))?\\b|\\b" + AMOUNT + "\\s?(?:USD|EUR|GBP|INR|AUD|CAD|€)(?!\\w)");
    private static final Pattern STATE = Pattern.compile("(?i)\\b(?:(?:currently |temporarily )?(?:out of stock|in stock|"
            + "sold out|unavailable|available|discontinued|back-?ordered|waitlist(?:ed)?)|"
            + "(?:applications?|registrations?|enrol?lments?|admissions?|bookings?)\\s+(?:(?:is|are)\\s+)?(?:now\\s+)?"
            + "(?:open|closed|paused|suspended))\\b");
    private static final Pattern ELIGIBILITY = Pattern.compile("(?i)\\b(?:eligib\\w*|c?gpa|backlogs?|graduat\\w*|"
            + "passing year|passout|degree|qualifications?|candidates? (?:must|may|should|with)|"
            + "years? of experience|age limit|minimum (?:marks|percentage|age))\\b");
    private static final Pattern POLICY = Pattern.compile("(?i)\\b(?:polic(?:y|ies)|terms|privacy|refunds?|consent|liabilit\\w+|"
            + "agreement|prohibited|personal data|data retention|cancellation|warranty|third part(?:y|ies))\\b");

    @Override
    public List<Observation> classify(List<DiffSegment> changes) {
        return changes.stream().map(RuleBasedClassifier::classify).toList();
    }

    private static Observation classify(DiffSegment change) {
        String before = change.oldText();
        String after = change.newText();

        List<String> oldPrices = find(PRICE, before);
        List<String> newPrices = find(PRICE, after);
        if (!oldPrices.equals(newPrices)) {
            return values(ChangeCategory.PRICE, change, oldPrices, newPrices, "price");
        }
        List<String> oldDates = DateText.find(before);
        List<String> newDates = DateText.find(after);
        if (!oldDates.equals(newDates) && (DateText.isDeadline(before) || DateText.isDeadline(after))) {
            return values(ChangeCategory.DEADLINE, change, oldDates, newDates, "deadline-date");
        }
        List<String> oldStates = lower(find(STATE, before));
        List<String> newStates = lower(find(STATE, after));
        if (!oldStates.equals(newStates)) {
            return values(ChangeCategory.AVAILABILITY, change, oldStates, newStates, "availability-state");
        }
        if (matches(ELIGIBILITY, before, after)) {
            return raw(ChangeCategory.ELIGIBILITY, change, "eligibility-terms");
        }
        if (matches(POLICY, before, after)) {
            return raw(ChangeCategory.POLICY, change, "policy-terms");
        }
        return raw(ChangeCategory.GENERAL, change, "none");
    }

    /** Quotes the value only when exactly one value differs on each side. Otherwise the raw text speaks for itself. */
    private static Observation values(ChangeCategory category, DiffSegment change, List<String> before,
                                      List<String> after, String rule) {
        List<String> gone = new ArrayList<>(before);
        after.forEach(gone::remove);
        List<String> fresh = new ArrayList<>(after);
        before.forEach(fresh::remove);
        boolean certain = gone.size() <= 1 && fresh.size() <= 1;
        String oldValue = certain && !gone.isEmpty() ? gone.get(0) : null;
        String newValue = certain && !fresh.isEmpty() ? fresh.get(0) : null;
        return new Observation(category, label(category, change), oldValue, newValue,
                change.oldText(), change.newText(), rule);
    }

    private static Observation raw(ChangeCategory category, DiffSegment change, String rule) {
        return new Observation(category, label(category, change), null, null, change.oldText(), change.newText(), rule);
    }

    private static String label(ChangeCategory category, DiffSegment change) {
        return category.label() + " " + change.type().name().toLowerCase(Locale.ROOT);
    }

    private static List<String> find(Pattern pattern, String text) {
        List<String> found = new ArrayList<>();
        if (text != null) {
            Matcher matcher = pattern.matcher(text);
            while (matcher.find()) {
                found.add(matcher.group().strip());
            }
        }
        return found;
    }

    private static List<String> lower(List<String> values) {
        return values.stream().map(v -> v.toLowerCase(Locale.ROOT)).toList();
    }

    private static boolean matches(Pattern pattern, String before, String after) {
        return (before != null && pattern.matcher(before).find()) || (after != null && pattern.matcher(after).find());
    }
}
