package mimir.sim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

import mimir.model.EventLog;

/**
 * Message-passing sink for decision events. Zone workers put events on a
 * BlockingQueue; one journal thread takes them off and stores them.
 *
 * Thread safety argument: workers only touch the queue (thread-safe). The
 * `events` list is written only by the journal thread; it is read by others only
 * after close() has joined that thread, and Thread.join gives the happens-before
 * edge that makes every write visible.
 */
final class EventJournal {

    private static final EventLog POISON = new EventLog("__end__", 0, 0, 0,
            Collections.<String>emptyList(), Collections.<Double>emptyList(), 0, 0, Collections.<String>emptyList(), "none");

    private final BlockingQueue<EventLog> queue = new LinkedBlockingQueue<>();
    private final List<EventLog> events = new ArrayList<>();
    private final Thread thread;

    EventJournal() {
        thread = new Thread(this::drain, "event-journal");
        thread.start();
    }

    private void drain() {
        try {
            while (true) {
                EventLog e = queue.take();
                if (e == POISON) {
                    return;
                }
                events.add(e);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Called by any worker thread. */
    void submit(EventLog e) throws InterruptedException {
        queue.put(e);
    }

    /** Stops the journal after every submitted event is stored, and returns them sorted by zone then day. */
    List<EventLog> close() throws InterruptedException {
        queue.put(POISON);
        thread.join();
        List<EventLog> sorted = new ArrayList<>(events);
        Collections.sort(sorted, Comparator.comparing(EventLog::zoneId).thenComparingInt(EventLog::day));
        return Collections.unmodifiableList(sorted);
    }
}
