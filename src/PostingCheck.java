import java.io.IOException;
import java.time.LocalDate;
import java.util.Locale;

record PostingCheck(String summary, String explanation) {
    private static final String REMOVED = "Likely removed";
    private static final String CLOSED = "Appears closed or removed";
    private static final String UNVERIFIED = "Couldn’t verify";

    private static final String LIMITED = "Not checked";

    /** Whether the site is refusing visits, which says nothing about the posting. */
    boolean limited() {
        return summary.equals(LIMITED);
    }

    boolean closed() {
        return summary.equals(REMOVED) || summary.equals(CLOSED);
    }

    boolean unverified() {
        return summary.equals(UNVERIFIED);
    }

    static PostingCheck check(JobApplication job) {
        PostingDetails details;
        try {
            details = PostingDetails.fetch(job.link);
        } catch (PostingDetails.HttpFailure failure) {
            if (failure.status == 404 || failure.status == 410) {
                return new PostingCheck(REMOVED, failure.getMessage());
            }
            if (failure.limited()) {
                return new PostingCheck(LIMITED, "The site is limiting visits. Wait a while, then check again.");
            }
            return new PostingCheck(UNVERIFIED, failure.getMessage());
        } catch (PostingDetails.PostingReplaced replaced) {
            return new PostingCheck(CLOSED, replaced.getMessage());
        } catch (IOException exception) {
            return new PostingCheck(UNVERIFIED, "The posting page could not be read.");
        }

        if (details.closed()) {
            return new PostingCheck(CLOSED,
                    "The page displays an explicit closure or removal notice.");
        }
        LocalDate currentDate = details.postedOn();
        if (currentDate == null) {
            if (names(details.title(), job.title)) {
                return new PostingCheck("Still online", "The page still shows this job, but gives no exact posting date.");
            }
            return new PostingCheck(UNVERIFIED,
                    "The page opened, but it shows no posting date and its title does not match this job.");
        }
        if (job.postedOn == null) {
            return new PostingCheck("Posting date found", "Date on site: "
                    + JobApplication.formatPostingDate(currentDate)
                    + "\nEdit the application to save this date and detect later changes.");
        }
        String dates = "Saved date: " + job.formattedPostingDate()
                + "\nDate on site: " + JobApplication.formatPostingDate(currentDate);
        if (currentDate.isAfter(job.postedOn)) {
            return new PostingCheck("Possibly reposted", dates);
        }
        if (currentDate.isBefore(job.postedOn)) {
            return new PostingCheck("Site shows an earlier posting date", dates);
        }
        return new PostingCheck("Posting date matches", dates);
    }

    // The saved title can be the page's whole title or only its start.
    private static boolean names(String pageTitle, String title) {
        String page = pageTitle.toLowerCase(Locale.ROOT);
        String saved = title.strip().toLowerCase(Locale.ROOT);
        return !page.isBlank() && (startsWithWords(page, saved) || startsWithWords(saved, page));
    }

    private static boolean startsWithWords(String text, String start) {
        return !start.isEmpty() && text.startsWith(start)
                && (text.length() == start.length() || !Character.isLetterOrDigit(text.charAt(start.length())));
    }
}
