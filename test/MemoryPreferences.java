import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/** Keeps preferences in memory so that window tests never read or change the real ones. */
public final class MemoryPreferences implements PreferencesFactory {
    private static final Preferences ROOT = new Node(null, "");

    @Override public Preferences systemRoot() { return ROOT; }
    @Override public Preferences userRoot() { return ROOT; }

    static boolean active() {
        return Preferences.userRoot() == ROOT;
    }

    private static final class Node extends AbstractPreferences {
        private final Map<String, String> values = new HashMap<>();

        Node(AbstractPreferences parent, String name) {
            super(parent, name);
        }

        @Override protected void putSpi(String key, String value) { values.put(key, value); }
        @Override protected String getSpi(String key) { return values.get(key); }
        @Override protected void removeSpi(String key) { values.remove(key); }
        @Override protected void removeNodeSpi() { }
        @Override protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
        @Override protected String[] childrenNamesSpi() { return new String[0]; }
        @Override protected AbstractPreferences childSpi(String name) { return new Node(this, name); }
        @Override protected void syncSpi() { }
        @Override protected void flushSpi() { }
    }
}
