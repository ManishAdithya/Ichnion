package dev.ichnion.common.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Finds dates as written. Values are quoted from the page, never reinterpreted, so 03/04 stays 03/04. */
final class DateText {

    private static final String MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|"
            + "sept?(?:ember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";
    private static final String DAY = "\\d{1,2}(?:st|nd|rd|th)?";
    private static final String YEAR = "(?:,?\\s+\\d{4})?";
    private static final Pattern DATE = Pattern.compile("(?i)\\b(?:"
            + MONTH + "\\s+" + DAY + "\\b" + YEAR
            + "|" + DAY + "\\s+(?:of\\s+)?" + MONTH + "(?![a-z])" + YEAR
            + "|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/.-]\\d{1,2}[/.-]\\d{2,4})");

    private static final Pattern DEADLINE_CONTEXT = Pattern.compile("(?i)\\b(?:deadline|last date|final date|closing date|"
            + "due(?: date| by| on)?|apply (?:by|before|until)|clos(?:e|es|ed|ing)|until|no later than|expir(?:es?|y|ing)|"
            + "ends?(?: on)?|submi(?:t|ssions?)|register by|registration|applications?)\\b");

    private DateText() {
    }

    static List<String> find(String text) {
        List<String> dates = new ArrayList<>();
        if (text != null) {
            var matcher = DATE.matcher(text);
            while (matcher.find()) {
                dates.add(matcher.group().strip());
            }
        }
        return dates;
    }

    static boolean isDeadline(String text) {
        return text != null && DEADLINE_CONTEXT.matcher(text).find();
    }
}
