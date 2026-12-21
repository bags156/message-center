package io.github.bags156.messagecenter;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** The every-30-minutes check (KeepAlive): brings the panel and connection back if they were closed; otherwise nothing. */
public final class KeepAliveJob extends JobService {
    @Override public boolean onStartJob(JobParameters params) { KeepAlive.revive(this, "check"); return false; }
    @Override public boolean onStopJob(JobParameters params) { return false; }
}
