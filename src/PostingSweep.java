import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.IntConsumer;

/** Checks several postings and records each result. */
final class PostingSweep {
    private static final int SITES_AT_ONCE = 4;

    /** Recorded is false when the result could not be saved to the check history. */
    record Result(JobApplication job, PostingCheck check, boolean recorded) {}

    private final ApplicationStore store;
    private final List<JobApplication> jobs;
    private final Function<JobApplication, PostingCheck> checker;
    private final Duration pause;
    private final Map<JobApplication, Result> results = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newFixedThreadPool(SITES_AT_ONCE,
            Thread.ofPlatform().daemon().factory());

    PostingSweep(ApplicationStore store, List<JobApplication> jobs,
                 Function<JobApplication, PostingCheck> checker, Duration pause) {
        this.store = store;
        this.jobs = List.copyOf(jobs);
        this.checker = checker;
        this.pause = pause;
    }

    /** Returns the results in the original order. They are incomplete after a stop. */
    List<Result> run(IntConsumer progress) throws InterruptedException {
        // Check each site one posting at a time, with a pause, so that it does not get many requests at once.
        Map<String, List<JobApplication>> sites = new LinkedHashMap<>();
        for (JobApplication job : jobs) {
            sites.computeIfAbsent(job.link.getHost().toLowerCase(Locale.ROOT), host -> new ArrayList<>()).add(job);
        }
        synchronized (workers) {
            if (!workers.isShutdown()) {
                sites.values().forEach(site -> workers.execute(() -> checkSite(site, progress)));
                workers.shutdown();
            }
        }
        workers.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
        return jobs.stream().filter(results::containsKey).map(results::get).toList();
    }

    void stop() {
        synchronized (workers) {
            workers.shutdownNow();
        }
    }

    private void checkSite(List<JobApplication> site, IntConsumer progress) {
        for (int index = 0; index < site.size(); index++) {
            if (index > 0) {
                try {
                    Thread.sleep(pause);
                } catch (InterruptedException exception) {
                    return;
                }
            }
            JobApplication job = site.get(index);
            PostingCheck check = checker.apply(job);
            // A stopped request says nothing about the posting.
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            if (check.limited()) {
                // More requests would only prolong the limit, so leave the rest of this site for later.
                for (JobApplication postponed : site.subList(index, site.size())) {
                    results.put(postponed, new Result(postponed, check, true));
                    progress.accept(results.size());
                }
                return;
            }
            boolean recorded = true;
            try {
                store.recordCheck(job, check);
            } catch (IOException exception) {
                recorded = false;
            }
            results.put(job, new Result(job, check, recorded));
            progress.accept(results.size());
        }
    }
}
