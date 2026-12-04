package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ActionQueueTest {
    private static Action action(String id, int priority) {
        return new Action(id, priority, () -> { });
    }

    @Test
    void higherPriorityPolledFirst() {
        ActionQueue q = new ActionQueue(10);
        q.offer(action("low", 1));
        q.offer(action("high", 50));
        q.offer(action("mid", 10));
        assertEquals("high", q.poll().id());
        assertEquals("mid", q.poll().id());
        assertEquals("low", q.poll().id());
        assertNull(q.poll());
    }

    @Test
    void deduplicatesById() {
        ActionQueue q = new ActionQueue(10);
        assertTrue(q.offer(action("x", 1)));
        assertTrue(q.offer(action("x", 5)));
        assertEquals(1, q.size());
        assertEquals(5, q.poll().priority());
    }

    @Test
    void maxSizeEnforced() {
        ActionQueue q = new ActionQueue(2);
        assertTrue(q.offer(action("a", 1)));
        assertTrue(q.offer(action("b", 1)));
        assertFalse(q.offer(action("c", 1)));
        assertEquals(2, q.size());
        assertFalse(q.contains("c"));
    }

    @Test
    void removeById() {
        ActionQueue q = new ActionQueue(5);
        q.offer(action("a", 1));
        assertTrue(q.removeById("a"));
        assertFalse(q.removeById("a"));
        assertTrue(q.isEmpty());
    }

    @Test
    void pollTimeoutReturnsNull() throws Exception {
        ActionQueue q = new ActionQueue(5);
        assertNull(q.poll(30));
    }

    @Test
    void pollWakesWhenOffered() throws Exception {
        ActionQueue q = new ActionQueue(5);
        AtomicReference<Action> got = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                got.set(q.poll(5000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });
        t.start();
        Thread.sleep(50);
        q.offer(action("wake", 1));
        assertTrue(done.await(3, java.util.concurrent.TimeUnit.SECONDS));
        assertNotNull(got.get());
        assertEquals("wake", got.get().id());
    }
}
