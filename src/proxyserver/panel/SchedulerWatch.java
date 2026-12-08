package proxyserver.panel;

import github.alexozk.scheduler.Scheduler;
import github.alexozk.service.Service;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns on what the panel shows about the schedulers: the last finished
 * schedulers ({@link Scheduler#setRecentlyFinishedSize(int)}) and, every 2
 * seconds, the log of completed tasks of each running scheduler that has none
 * yet ({@link Scheduler#setLogSize(int)}).
 *
 * @author alexo
 */
public final class SchedulerWatch extends Service<Void> {

    private final int taskLog;

    /**
     * Creates the watch; call {@link #start()}.
     *
     * @param finished how many finished schedulers are kept
     * @param taskLog how many completed tasks each scheduler keeps
     */
    public SchedulerWatch(int finished, int taskLog) {
        super("Panel scheduler watch", 2000, false, true);
        this.taskLog = taskLog;
        if (Scheduler.getRecentlyFinishedSize() < finished) {
            Scheduler.setRecentlyFinishedSize(finished);
        }
    }

    @Override
    protected void startup() {
        execute();
    }

    @Override
    protected void execute() {
        List<Scheduler> alive;
        synchronized (Scheduler.ALL_ALIVE_SCHEDULERS) {
            alive = new ArrayList<>(Scheduler.ALL_ALIVE_SCHEDULERS);
        }
        for (Scheduler scheduler : alive) {
            if (scheduler.getLogSize() == 0 && !scheduler.isShutdown()) {
                scheduler.setLogSize(taskLog);
            }
        }
    }
}
