package io.elasticore.springboot3.mapper;

import io.elasticore.springboot3.bean.PortRows;
import jakarta.persistence.Tuple;
import jakarta.persistence.TupleElement;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.BeanWrapper;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.data.domain.Page;

import java.beans.PropertyDescriptor;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Rows of a projecting query, as the DTO the query declares.
 *
 * A repository query whose result is a DTO - a report, a summary, a join -
 * returns tuples, and each column is set on the DTO property of the same
 * name: the alias in the query ({@code SELECT p.name AS partnerName}).
 * Matching ignores case and underscores, because a native query's aliases
 * come back as the database spells them (PARTNER_NAME on H2 and Oracle,
 * partner_name on PostgreSQL). Values are converted to the property's type -
 * a Long count into an Integer, a Timestamp into a LocalDateTime.
 */
public final class TupleMapper {

    private TupleMapper() {
    }

    /** The properties of each type by their key, gone with the class itself. */
    private static final ClassValue<Map<String, String>> PROPERTIES = new ClassValue<>() {
        @Override
        protected Map<String, String> computeValue(Class<?> type) {
            Map<String, String> byKey = new HashMap<>();
            for (PropertyDescriptor pd : BeanUtils.getPropertyDescriptors(type)) {
                if (pd.getWriteMethod() != null) byKey.put(key(pd.getName()), pd.getName());
            }
            return byKey;
        }
    };

    public static <T> List<T> list(List<Tuple> rows, Class<T> type) {
        List<T> out = new ArrayList<>(rows == null ? 0 : rows.size());
        if (rows != null) for (Tuple row : rows) out.add(one(row, type));
        return out;
    }

    public static <T> Page<T> page(Page<Tuple> rows, Class<T> type) {
        return rows.map(row -> one(row, type));
    }

    public static <T> Optional<T> optional(Optional<Tuple> row, Class<T> type) {
        return row.map(r -> one(r, type));
    }

    public static <T> T one(Tuple row, Class<T> type) {
        if (row == null) return null;
        T target;
        try {
            target = type.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(type.getName() + " needs a no-argument constructor to receive query rows", e);
        }
        BeanWrapper bean = new BeanWrapperImpl(target);
        bean.setConversionService(DefaultConversionService.getSharedInstance());
        Map<String, String> properties = PROPERTIES.get(type);
        for (TupleElement<?> element : row.getElements()) {
            String alias = element.getAlias();
            if (alias == null) {
                throw new IllegalStateException("A column of the query for " + type.getSimpleName()
                        + " has no alias. Name each column after the property it fills: SELECT x AS propertyName");
            }
            String property = properties.get(key(alias));
            if (property == null) continue;
            bean.setPropertyValue(property, value(row.get(element), bean.getPropertyType(property)));
        }
        return target;
    }

    /** An enum by its stored code, and a date or time, as a DBMS port reads them; the rest is Spring's to convert. */
    private static Object value(Object read, Class<?> type) {
        if (read == null || type == null || "".equals(read)) return read;
        boolean asPort = type.isEnum() || (DATES.contains(type) && !(read instanceof CharSequence));
        return asPort ? PortRows.value(read, type) : read;
    }

    private static final Set<Class<?>> DATES = Set.of(
            LocalDate.class,
            LocalDateTime.class,
            LocalTime.class,
            Instant.class,
            OffsetDateTime.class,
            ZonedDateTime.class);

    private static String key(String name) {
        return name.replace("_", "").toLowerCase(Locale.ROOT);
    }
}
