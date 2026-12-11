package org.jahia.modules.formidable.cases;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

/**
 * A fixed-window counter per key, in memory: at most {@code limit} events per key in each window. A window starts at
 * the key's first event and lasts {@code window}. Keys are expected to be already hashed or short (an address, a
 * session id hash, a recipient hash): the limiter never keeps a mailbox in clear. The map is bounded: past
 * {@link #MAX_KEYS} the expired windows are dropped, and when it is still full the oldest quarter goes, so an attacker
 * who varies the key cannot grow memory.
 *
 * <p>Per JVM, not per cluster: on a cluster each node counts for itself. Thread-safe: every method is synchronised on
 * the limiter.</p>
 */
public final class RateLimiter {

    /** The most keys kept at once. */
    static final int MAX_KEYS = 10_000;

    private record Window(long startMillis, int count) {
    }

    private final Clock clock;
    private final Duration window;
    private final Map<String, Window> windows = new HashMap<>();

    /**
     * @param clock  the time source
     * @param window the length of a window
     */
    public RateLimiter(Clock clock, Duration window) {
        this.clock = clock;
        this.window = window;
    }

    /**
     * Counts one event for the key when the window still has room.
     *
     * @param key   what is limited (an address, a hash)
     * @param limit events per window; zero or less allows none
     * @return whether the event is allowed (and counted)
     */
    public synchronized boolean allow(String key, int limit) {
        if (limit <= 0) {
            return false;
        }
        long now = clock.millis();
        Window current = windows.get(key);
        if (current == null || now - current.startMillis() >= window.toMillis()) {
            makeRoom(now);
            windows.put(key, new Window(now, 1));
            return true;
        }
        if (current.count() >= limit) {
            return false;
        }
        windows.put(key, new Window(current.startMillis(), current.count() + 1));
        return true;
    }

    /**
     * @param key   what is limited
     * @param limit events per window; zero or less allows none
     * @return whether one more event would be allowed, without counting it
     */
    public synchronized boolean hasRoom(String key, int limit) {
        if (limit <= 0) {
            return false;
        }
        Window current = windows.get(key);
        return current == null || clock.millis() - current.startMillis() >= window.toMillis() || current.count() < limit;
    }

    /** Counts one event for the key, whatever the limit (an event that already happened). */
    public synchronized void count(String key) {
        long now = clock.millis();
        Window current = windows.get(key);
        if (current == null || now - current.startMillis() >= window.toMillis()) {
            makeRoom(now);
            windows.put(key, new Window(now, 1));
        } else {
            windows.put(key, new Window(current.startMillis(), current.count() + 1));
        }
    }

    /** @return the number of keys kept, for the tests */
    synchronized int size() {
        return windows.size();
    }

    private void makeRoom(long now) {
        if (windows.size() < MAX_KEYS) {
            return;
        }
        windows.values().removeIf(w -> now - w.startMillis() >= window.toMillis());
        if (windows.size() < MAX_KEYS) {
            return;
        }
        windows.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(Comparator.comparingLong(Window::startMillis)))
                .limit(MAX_KEYS / 4L).map(Map.Entry::getKey).toList()
                .forEach(windows::remove);
    }
}
