import java.util.HashMap;
import java.util.Map;

public class Scope {
    public final Scope parent;
    private final Map<String, Type> symbols = new HashMap<>();

    public Scope(Scope parent) {
        this.parent = parent;
    }

    public void put(String name, Type type) {
        symbols.put(name, type);
    }

    public Type lookup(String name) {
        for (Scope scope = this; scope != null; scope = scope.parent) {
            Type type = scope.symbols.get(name);
            if (type != null) return type;
        }
        return null;
    }

    public boolean containsInCurrentScope(String name) {
        return symbols.containsKey(name);
    }
}
