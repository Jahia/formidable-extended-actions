package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeIteratorWrapper;
import org.jahia.services.content.JCRNodeWrapper;

import org.jahia.services.content.JCRPropertyWrapper;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Nodes of a form as the code under test reads them: a name, an identifier, types, boolean properties and children. */
final class FakeNodes {

    private FakeNodes() {
    }

    /** A node under construction. */
    static final class Builder {
        private final String name;
        private final String id;
        private final Set<String> types;
        private final Map<String, Boolean> flags = new HashMap<>();
        private final List<JCRNodeWrapper> children = new ArrayList<>();
        private boolean fields;

        Builder(String name, String id, String... types) {
            this.name = name;
            this.id = id;
            this.types = Set.of(types);
        }

        Builder flag(String property, boolean value) {
            flags.put(property, value);
            return this;
        }

        Builder child(JCRNodeWrapper node) {
            children.add(node);
            return this;
        }

        /** Marks this node as holding the {@code fields} child that is its first child. */
        Builder withFields() {
            fields = true;
            return this;
        }

        JCRNodeWrapper build() {
            return (JCRNodeWrapper) Proxy.newProxyInstance(JCRNodeWrapper.class.getClassLoader(), new Class<?>[]{JCRNodeWrapper.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getName" -> name;
                        case "getIdentifier" -> id;
                        case "isNodeType" -> types.contains((String) args[0]);
                        case "hasProperty" -> flags.containsKey((String) args[0]);
                        case "getProperty" -> property(flags.get((String) args[0]));
                        case "hasNode" -> fields && "fields".equals(args[0]);
                        case "getNode" -> children.get(0);
                        case "getNodes" -> iterator(children);
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "node " + name;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private static JCRPropertyWrapper property(boolean value) {
        return (JCRPropertyWrapper) Proxy.newProxyInstance(JCRPropertyWrapper.class.getClassLoader(), new Class<?>[]{JCRPropertyWrapper.class},
                (proxy, method, args) -> "getBoolean".equals(method.getName()) ? value : null);
    }

    private static JCRNodeIteratorWrapper iterator(List<JCRNodeWrapper> nodes) {
        Iterator<JCRNodeWrapper> it = nodes.iterator();
        return (JCRNodeIteratorWrapper) Proxy.newProxyInstance(JCRNodeIteratorWrapper.class.getClassLoader(),
                new Class<?>[]{JCRNodeIteratorWrapper.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "hasNext" -> it.hasNext();
                    case "nextNode", "next" -> it.next();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
