package dev.ichnion.common.engine;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads recruitment facts that are written explicitly on the page. If the page states a field twice with different
 * values the field is marked uncertain, and callers fall back to the raw text.
 */
public final class JobFieldExtractor {

    private static final String NUMBER = "(\\d+|one|two|three|four|five|six)";
    private static final List<String> WORDS = List.of("one", "two", "three", "four", "five", "six");

    private static final Pattern NO_BACKLOG = Pattern.compile(
            "(?i)\\b(?:no|zero|without(?: any)?|not have(?: any)?)\\s+((?:(?:active|current|standing|pending|live)\\s+)?)backlogs?\\b");
    private static final Pattern SOME_BACKLOG = Pattern.compile(
            "(?i)\\b(?:up to|maximum(?: of)?|max\\.?|at most|not more than|no more than)\\s+" + NUMBER
                    + "\\s+((?:(?:active|current|standing|pending|live)\\s+)?)backlogs?\\b");
    private static final Pattern CGPA = Pattern.compile(
            "(?i)\\bC?GPA\\b(?:\\s*(?:of|is|should be|must be|at least|minimum|above|>=|≥|:|\\||-|–))*\\s*(\\d{1,2}(?:\\.\\d+)?)"
                    + "|\\b(\\d{1,2}(?:\\.\\d+)?)\\s*(?:\\+|/\\s*10)?\\s*C?GPA\\b");
    private static final Pattern YEAR_CONTEXT = Pattern.compile(
            "(?i)\\b(?:batch(?:es)?|graduat(?:es?|ing|ion)|pass(?:ing|ed)?[- ]?out|year of passing|passing year)\\b");
    private static final Pattern YEAR = Pattern.compile("\\b20\\d{2}\\b");
    private static final Pattern SKILLS = labelled("(?:required |key |must[- ]have |technical )?skills?(?: required)?");
    private static final Pattern LOCATION = labelled("(?:job |work |hiring |office )?locations?");
    private static final Pattern CRITERIA = labelled("eligibility(?: criteria)?");

    public Map<JobField, ExtractedField> extract(List<String> lines) {
        Map<JobField, ExtractedField> fields = new EnumMap<>(JobField.class);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String next = i + 1 < lines.size() ? lines.get(i + 1) : null;
            add(fields, JobField.BACKLOGS, backlogs(line), line);
            add(fields, JobField.MIN_CGPA, cgpa(line), line);
            add(fields, JobField.GRADUATION_YEAR, years(line), line);
            if (DateText.isDeadline(line)) {
                List<String> dates = DateText.find(line);
                if (dates.size() == 1) {
                    add(fields, JobField.DEADLINE, dates.get(0), line);
                }
            }
            addLabelled(fields, JobField.SKILLS, SKILLS, line, next);
            addLabelled(fields, JobField.LOCATION, LOCATION, line, next);
            addLabelled(fields, JobField.ELIGIBILITY, CRITERIA, line, next);
        }
        return fields;
    }

    /** Differences between two extractions. Uncertain or missing values are left to the raw diff. */
    public List<Observation> compare(Map<JobField, ExtractedField> before, Map<JobField, ExtractedField> after) {
        List<Observation> found = new ArrayList<>();
        for (JobField field : JobField.values()) {
            ExtractedField a = before.get(field);
            ExtractedField b = after.get(field);
            if (a != null && b != null && a.certain() && b.certain() && !a.value().equalsIgnoreCase(b.value())) {
                found.add(new Observation(field.category(), field.label() + " updated", a.value(), b.value(),
                        a.source(), b.source(), "job-field:" + field.name()));
            }
        }
        return found;
    }

    private static void add(Map<JobField, ExtractedField> fields, JobField field, String value, String source) {
        if (value == null) {
            return;
        }
        ExtractedField existing = fields.get(field);
        if (existing == null) {
            fields.put(field, new ExtractedField(value, source));
        } else if (!value.equalsIgnoreCase(existing.value())) {
            fields.put(field, new ExtractedField(null, existing.source()));
        }
    }

    private static void addLabelled(Map<JobField, ExtractedField> fields, JobField field, Pattern label, String line, String next) {
        Matcher matcher = label.matcher(line);
        if (matcher.matches()) {
            String inline = matcher.group(1);
            boolean useNext = inline == null || inline.isBlank();
            String value = useNext ? next : inline;
            if (value != null && value.length() <= 400) {
                add(fields, field, value.strip(), useNext ? line + " " + value : line);
            }
        }
    }

    private static String backlogs(String line) {
        Matcher some = SOME_BACKLOG.matcher(line);
        if (some.find()) {
            int count = WORDS.indexOf(some.group(1).toLowerCase(Locale.ROOT)) + 1;
            String number = count > 0 ? String.valueOf(count) : some.group(1);
            return "Maximum " + number + " " + some.group(2).toLowerCase(Locale.ROOT) + (number.equals("1") ? "backlog" : "backlogs");
        }
        Matcher none = NO_BACKLOG.matcher(line);
        return none.find() ? "No " + none.group(1).toLowerCase(Locale.ROOT) + "backlogs" : null;
    }

    private static String cgpa(String line) {
        Matcher matcher = CGPA.matcher(line);
        if (!matcher.find()) {
            return null;
        }
        String value = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
        return Double.parseDouble(value) <= 10 ? value : null;
    }

    private static String years(String line) {
        if (!YEAR_CONTEXT.matcher(line).find()) {
            return null;
        }
        TreeSet<String> years = new TreeSet<>();
        Matcher matcher = YEAR.matcher(line);
        while (matcher.find()) {
            years.add(matcher.group());
        }
        return years.isEmpty() ? null : String.join(", ", years);
    }

    /** "Label: value", "Label | value" (a table row), or the label alone with its value on the next line. */
    private static Pattern labelled(String label) {
        return Pattern.compile("(?i)^" + label + "\\s*(?:[:|\\-–]\\s*(.*))?$");
    }
}
