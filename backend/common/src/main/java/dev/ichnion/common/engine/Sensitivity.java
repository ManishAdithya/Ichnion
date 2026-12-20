package dev.ichnion.common.engine;

/** How relevant a change has to be before the owner is told about it. Every change is recorded regardless. */
public enum Sensitivity {
    LOW(45), MEDIUM(15), HIGH(0);

    private final int minimumScore;

    Sensitivity(int minimumScore) {
        this.minimumScore = minimumScore;
    }

    public int minimumScore() {
        return minimumScore;
    }
}
