package art.arcane.optics.render.table;

import java.util.Map;
import java.util.TreeMap;

/**
 * First-fit ranges of one growable span, for meshes packed into a shared buffer. Freed ranges merge with their free
 * neighbours. When nothing fits, the caller grows the span with {@link #grow} and allocates again. Not thread safe.
 */
public final class RangeAllocator {
    private final TreeMap<Long, Long> free = new TreeMap<>();
    private long capacity;
    private long used;

    public RangeAllocator(long capacity) {
        if (capacity < 0L) {
            throw new IllegalArgumentException("Capacity must not be negative: " + capacity);
        }
        this.capacity = capacity;
        if (capacity > 0L) {
            free.put(0L, capacity);
        }
    }

    public long capacity() {
        return capacity;
    }

    public long used() {
        return used;
    }

    /** The first offset that is a multiple of {@code alignment} and starts {@code size} free units, or -1 when none fits. */
    public long allocate(long size, long alignment) {
        if (size <= 0L || alignment <= 0L) {
            throw new IllegalArgumentException("Size and alignment must be positive: " + size + ", " + alignment);
        }
        for (Map.Entry<Long, Long> block : free.entrySet()) {
            long start = block.getKey();
            long end = start + block.getValue();
            long aligned = Math.ceilDiv(start, alignment) * alignment;
            if (aligned + size > end) {
                continue;
            }
            free.remove(start);
            if (aligned > start) {
                free.put(start, aligned - start);
            }
            if (aligned + size < end) {
                free.put(aligned + size, end - aligned - size);
            }
            used += size;
            return aligned;
        }
        return -1L;
    }

    public void free(long offset, long size) {
        if (offset < 0L || size <= 0L || offset + size > capacity) {
            throw new IllegalArgumentException("Range " + offset + "+" + size + " lies outside " + capacity);
        }
        Map.Entry<Long, Long> before = free.floorEntry(offset);
        if (before != null && before.getKey() + before.getValue() > offset) {
            throw new IllegalArgumentException("Range " + offset + "+" + size + " is already free");
        }
        Map.Entry<Long, Long> after = free.ceilingEntry(offset);
        if (after != null && after.getKey() < offset + size) {
            throw new IllegalArgumentException("Range " + offset + "+" + size + " overlaps a free range");
        }
        long start = offset;
        long length = size;
        if (before != null && before.getKey() + before.getValue() == offset) {
            start = before.getKey();
            length += before.getValue();
            free.remove(before.getKey());
        }
        if (after != null && after.getKey() == offset + size) {
            length += after.getValue();
            free.remove(after.getKey());
        }
        free.put(start, length);
        used -= size;
    }

    /** Extends the span to {@code newCapacity}; ranges already handed out keep their offsets. */
    public void grow(long newCapacity) {
        if (newCapacity < capacity) {
            throw new IllegalArgumentException("Capacity cannot shrink from " + capacity + " to " + newCapacity);
        }
        if (newCapacity == capacity) {
            return;
        }
        Map.Entry<Long, Long> last = free.lastEntry();
        if (last != null && last.getKey() + last.getValue() == capacity) {
            free.put(last.getKey(), last.getValue() + newCapacity - capacity);
        } else {
            free.put(capacity, newCapacity - capacity);
        }
        capacity = newCapacity;
    }

    /** The capacity a span of {@code current} units should grow to so that {@code needed} more units can fit: doubling. */
    public static long grown(long current, long needed) {
        long target = Math.max(1L, current);
        while (target < current + needed) {
            target = Math.multiplyExact(target, 2L);
        }
        return target;
    }
}
