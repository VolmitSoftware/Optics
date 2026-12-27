package art.arcane.optics.shared;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * JVM-wide owner election for services that every embedded copy of Optics shares. The table lives in
 * {@link System#getProperties()} under {@link #PROPERTY} and holds only JDK types, so copies in other packages or class
 * loaders reach the same table. The key must never start with an Optics package name: shading relocates such strings.
 */
public final class SharedRuntime {
    public static final String VERSION = "1.0.1.1";
    public static final String PROPERTY = "optics.shared.runtime.v1";
    public static final String SERVICE = "service";
    public static final String RUNTIME_VERSION = "version";
    public static final String PROTOCOL = "protocol";
    public static final String EMBEDDER = "embedder";
    public static final String HANDLES = "handles";
    private static final String CANDIDATES = "candidates";
    private static final String OWNER = "owner";

    private SharedRuntime() {
    }

    public static Map<String, Object> register(String service, String version, int protocol, String embedder, Map<String, Object> handles) {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(embedder, "embedder");
        Objects.requireNonNull(handles, "handles");
        if (protocol < 1) {
            throw new IllegalArgumentException("Link protocol must be positive: " + protocol);
        }
        Map<String, Object> candidate = new HashMap<>();
        candidate.put(SERVICE, service);
        candidate.put(RUNTIME_VERSION, version);
        candidate.put(PROTOCOL, protocol);
        candidate.put(EMBEDDER, embedder);
        candidate.put(HANDLES, Collections.unmodifiableMap(new HashMap<>(handles)));
        Map<String, Object> published = Collections.unmodifiableMap(candidate);
        Properties properties = System.getProperties();
        synchronized (properties) {
            candidates(state(properties, service)).add(published);
        }
        return published;
    }

    public static Map<String, Object> owner(String service) {
        Objects.requireNonNull(service, "service");
        Properties properties = System.getProperties();
        synchronized (properties) {
            Map<String, Object> state = state(properties, service);
            Object sealed = state.get(OWNER);
            if (sealed != null) {
                return castCandidate(sealed);
            }
            Map<String, Object> elected = elect(candidates(state));
            if (elected != null) {
                state.put(OWNER, elected);
            }
            return elected;
        }
    }

    public static boolean owns(String service, Map<String, Object> candidate) {
        return candidate != null && owner(service) == candidate;
    }

    public static List<Map<String, Object>> candidates(String service) {
        Objects.requireNonNull(service, "service");
        Properties properties = System.getProperties();
        synchronized (properties) {
            return List.copyOf(candidates(state(properties, service)));
        }
    }

    public static Map<String, Object> elect(List<Map<String, Object>> candidates) {
        Map<String, Object> best = null;
        for (Map<String, Object> candidate : candidates) {
            if (best == null || compare(candidate, best) > 0) {
                best = candidate;
            }
        }
        return best;
    }

    public static int compare(Map<String, Object> left, Map<String, Object> right) {
        int version = compareVersions((String) left.get(RUNTIME_VERSION), (String) right.get(RUNTIME_VERSION));
        if (version != 0) {
            return version;
        }
        int protocol = Integer.compare((Integer) left.get(PROTOCOL), (Integer) right.get(PROTOCOL));
        if (protocol != 0) {
            return protocol;
        }
        return ((String) right.get(EMBEDDER)).compareTo((String) left.get(EMBEDDER));
    }

    public static int compareVersions(String left, String right) {
        String[] leftParts = left.split("[.+-]");
        String[] rightParts = right.split("[.+-]");
        int length = Math.max(leftParts.length, rightParts.length);
        for (int index = 0; index < length; index++) {
            String leftPart = index < leftParts.length ? leftParts[index] : "0";
            String rightPart = index < rightParts.length ? rightParts[index] : "0";
            int result = comparePart(leftPart, rightPart);
            if (result != 0) {
                return result;
            }
        }
        return 0;
    }

    private static int comparePart(String left, String right) {
        boolean leftNumeric = !left.isEmpty() && left.chars().allMatch(Character::isDigit);
        boolean rightNumeric = !right.isEmpty() && right.chars().allMatch(Character::isDigit);
        if (leftNumeric && rightNumeric) {
            return Long.compare(Long.parseLong(left), Long.parseLong(right));
        }
        if (leftNumeric != rightNumeric) {
            return leftNumeric ? 1 : -1;
        }
        return left.compareTo(right);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> state(Properties properties, String service) {
        Object table = properties.get(PROPERTY);
        if (!(table instanceof Map<?, ?>)) {
            table = new HashMap<String, Object>();
            properties.put(PROPERTY, table);
        }
        Map<String, Object> services = (Map<String, Object>) table;
        Object state = services.get(service);
        if (!(state instanceof Map<?, ?>)) {
            Map<String, Object> created = new HashMap<>();
            created.put(CANDIDATES, new ArrayList<Map<String, Object>>());
            services.put(service, created);
            return created;
        }
        return (Map<String, Object>) state;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> candidates(Map<String, Object> state) {
        return (List<Map<String, Object>>) state.get(CANDIDATES);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castCandidate(Object candidate) {
        return (Map<String, Object>) candidate;
    }
}
