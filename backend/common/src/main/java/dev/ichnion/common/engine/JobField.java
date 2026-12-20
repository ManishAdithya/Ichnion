package dev.ichnion.common.engine;

/** Facts a recruitment page commonly states. */
public enum JobField {
    GRADUATION_YEAR("Graduation year", ChangeCategory.ELIGIBILITY),
    MIN_CGPA("Minimum CGPA", ChangeCategory.ELIGIBILITY),
    BACKLOGS("Backlog restriction", ChangeCategory.ELIGIBILITY),
    ELIGIBILITY("Eligibility criteria", ChangeCategory.ELIGIBILITY),
    SKILLS("Required skills", ChangeCategory.ELIGIBILITY),
    DEADLINE("Application deadline", ChangeCategory.DEADLINE),
    LOCATION("Hiring location", ChangeCategory.GENERAL);

    private final String label;
    private final ChangeCategory category;

    JobField(String label, ChangeCategory category) {
        this.label = label;
        this.category = category;
    }

    public String label() {
        return label;
    }

    public ChangeCategory category() {
        return category;
    }
}
