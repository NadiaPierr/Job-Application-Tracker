import java.io.IOException;
import java.time.LocalDate;

record PostingCheck(String summary, String explanation) {
    static PostingCheck check(JobApplication job) {
        PostingDetails details;
        try {
            details = PostingDetails.fetch(job.link);
        } catch (PostingDetails.HttpFailure failure) {
            if (failure.status == 404 || failure.status == 410) {
                return new PostingCheck("Likely removed", failure.getMessage());
            }
            return new PostingCheck("Couldn’t verify", failure.getMessage());
        } catch (IOException exception) {
            return new PostingCheck("Couldn’t verify", "The posting page could not be read.");
        }

        if (details.closed()) {
            return new PostingCheck("Appears closed or removed",
                    "The page displays an explicit closure or removal notice.");
        }
        LocalDate currentDate = details.postedOn();
        if (currentDate == null) {
            return new PostingCheck("Couldn’t verify", "The page did not provide a clear posting date.");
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
}
