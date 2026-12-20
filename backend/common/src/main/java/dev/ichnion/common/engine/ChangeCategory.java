package dev.ichnion.common.engine;

/** What kind of change was seen, with the weight it contributes to the relevance score. */
public enum ChangeCategory {
    DEADLINE(40, "Deadline"),
    ELIGIBILITY(40, "Eligibility requirement"),
    PRICE(35, "Price"),
    AVAILABILITY(35, "Availability"),
    POLICY(25, "Policy"),
    GENERAL(10, "Content");

    private final int weight;
    private final String label;

    ChangeCategory(int weight, String label) {
        this.weight = weight;
        this.label = label;
    }

    public int weight() {
        return weight;
    }

    public String label() {
        return label;
    }
}
