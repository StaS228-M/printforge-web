package ua.edu.ldubgd.printforge.workshop;

public enum OrderStatus {
    PENDING("У черзі"),
    IN_PROGRESS("Друкується"),
    COMPLETED("Завершено"),
    CANCELLED("Скасовано");

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public boolean canDelete(boolean operator, boolean hasPrintJob) {
        return !hasPrintJob && (this == PENDING || (operator && this == CANCELLED));
    }
}
