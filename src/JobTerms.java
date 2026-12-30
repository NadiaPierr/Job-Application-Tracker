/** Where a job is done and what it pays. The workplace is null when it is not recorded. */
record JobTerms(String location, Workplace workplace, String salary) {
    static final JobTerms NONE = new JobTerms("", null, "");

    enum Workplace {
        REMOTE("Remote"), HYBRID("Hybrid"), ON_SITE("On-site");

        private final String label;

        Workplace(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    JobTerms {
        location = location.strip();
        salary = salary.strip();
    }

    String workplaceLabel() {
        return workplace == null ? "" : workplace.toString();
    }

    /** The location and workplace together, such as Athens (Hybrid). */
    String place() {
        return location.isEmpty() || workplace == null ? location + workplaceLabel()
                : location + " (" + workplace + ")";
    }
}
