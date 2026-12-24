package io.elasticore.springboot3.graphql;

import graphql.execution.ResultPath;
import graphql.execution.instrumentation.InstrumentationState;
import graphql.execution.instrumentation.SimplePerformantInstrumentation;
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters;
import graphql.schema.DataFetcher;
import io.elasticore.springboot3.mask.Mask;
import io.elasticore.springboot3.mask.MaskScope;
import io.elasticore.springboot3.mask.MaskedParts;
import io.elasticore.springboot3.mask.Masks;
import java.beans.Introspector;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GraphQL answers a {@link Mask} field masked, as the REST answers do. graphql-java reads a property through its
 * getter and never through the application's JSON, where the masks are applied; so what it reads is masked here, on
 * the way out: the text itself, each text of a list, or the masked parts of a value object. A mask of
 * {@link MaskScope#LIST} is applied where the answer has the value inside a list, at any depth.
 *
 * <p>Only what graphql-java reads by itself. A field an application answers with a method of its own
 * ({@code @SchemaMapping}) is that method's to decide.
 */
final class GraphQlMasks extends SimplePerformantInstrumentation {

    /** The masks of a class's properties by name, read once and let go with the class. */
    private static final ClassValue<Map<String, List<Mask>>> MASKS = new ClassValue<>() {
        @Override
        protected Map<String, List<Mask>> computeValue(Class<?> type) {
            return read(type);
        }
    };

    @Override
    public DataFetcher<?> instrumentDataFetcher(
            DataFetcher<?> dataFetcher, InstrumentationFieldFetchParameters parameters, InstrumentationState state) {
        if (!parameters.isTrivialDataFetcher()) return dataFetcher;
        Object source = parameters.getEnvironment().getSource();
        if (source == null) return dataFetcher;
        List<Mask> masks =
                of(source.getClass(), parameters.getEnvironment().getField().getName());
        if (masks.isEmpty()) return dataFetcher;
        boolean inList = inList(parameters.getExecutionStepInfo().getPath());
        return environment -> shown(dataFetcher.get(environment), masks, inList);
    }

    /** Whether the field is read of an item of a list: members, content[0], phone. */
    private static boolean inList(ResultPath path) {
        for (ResultPath at = path; at != null; at = at.getParent()) {
            if (at.isListSegment()) return true;
        }
        return false;
    }

    /** The masks of a property: of its field, or of its getter. Empty for a property without. */
    static List<Mask> of(Class<?> type, String property) {
        return MASKS.get(type).getOrDefault(property, List.of());
    }

    static Object shown(Object value, List<Mask> masks, boolean inList) {
        if (value == null) return null;
        Mask whole = MaskedParts.whole(masks);
        if (whole == null) return MaskedParts.shown(value, masks, inList);
        if (whole.scope() == MaskScope.LIST && !inList) return value;
        if (value instanceof Object[] items) return shown(Arrays.asList(items), masks, inList);
        if (value instanceof Iterable<?> items) {
            List<Object> shown = new ArrayList<>();
            for (Object item : items) shown.add(shown(item, masks, inList));
            return shown;
        }
        return Masks.of(whole).apply(String.valueOf(value));
    }

    private static Map<String, List<Mask>> read(Class<?> type) {
        Map<String, List<Mask>> masks = new HashMap<>();
        // The class's own before its parents', a field's before its getter's.
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) add(masks, f.getName(), f);
            }
            for (Method m : c.getDeclaredMethods()) {
                if (m.getParameterCount() == 0 && !Modifier.isStatic(m.getModifiers()))
                    add(masks, property(m.getName()), m);
            }
        }
        return masks;
    }

    private static void add(Map<String, List<Mask>> masks, String property, AnnotatedElement element) {
        Mask[] found = element.getAnnotationsByType(Mask.class);
        if (found.length > 0) masks.putIfAbsent(property, List.of(found));
    }

    private static String property(String getter) {
        if (getter.startsWith("get") && getter.length() > 3) return Introspector.decapitalize(getter.substring(3));
        if (getter.startsWith("is") && getter.length() > 2) return Introspector.decapitalize(getter.substring(2));
        return getter;
    }
}
