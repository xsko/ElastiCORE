package io.elasticore.base;

import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.BaseModelDomain;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * No test class leaves the domains it generated to the next one. The generator keeps every domain it loaded in static
 * maps - it runs once in a JVM, and a type of another domain is looked up there - and a test run has many: a unit test
 * that names an OrderStatus found the one a test before it had generated, and imported it from there.
 *
 * For every test class of the module, by META-INF/services and junit-platform.properties.
 */
public final class GeneratorContextExtension implements BeforeAllCallback, AfterAllCallback {

    private static final Map<Class<?>, String[]> STATE = new HashMap<Class<?>, String[]>();

    static {
        STATE.put(BaseECoreModelContext.class, new String[] {"STATIC_DOMAIN_MAP", "context", "tmpCtx"});
        STATE.put(BaseModelDomain.class, new String[] {"modelDomainMap", "currentModel"});
    }

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        Map<Field, Object> before = new HashMap<Field, Object>();
        for (Map.Entry<Class<?>, String[]> e : STATE.entrySet()) {
            for (String name : e.getValue()) {
                Field field = e.getKey().getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(null);
                before.put(field, value instanceof Map ? new HashMap<Object, Object>((Map<?, ?>) value) : value);
            }
        }
        store(context).put(context.getUniqueId(), before);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void afterAll(ExtensionContext context) throws Exception {
        Map<Field, Object> before = (Map<Field, Object>) store(context).remove(context.getUniqueId());
        for (Map.Entry<Field, Object> e : before.entrySet()) {
            if (e.getValue() instanceof Map) {
                Map<Object, Object> domains = (Map<Object, Object>) e.getKey().get(null);
                domains.clear();
                domains.putAll((Map<Object, Object>) e.getValue());
            } else {
                e.getKey().set(null, e.getValue());
            }
        }
    }

    private static ExtensionContext.Store store(ExtensionContext context) {
        return context.getStore(ExtensionContext.Namespace.create(GeneratorContextExtension.class));
    }
}
