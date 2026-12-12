package fr.renaud.routerdv;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Tâche périodique (15 min) : recalcule l'heure de départ. */
public class CheckJob extends JobService {
    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                Planner.plan(getApplicationContext());
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
