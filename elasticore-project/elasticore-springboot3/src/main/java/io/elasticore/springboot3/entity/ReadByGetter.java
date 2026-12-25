package io.elasticore.springboot3.entity;

import java.lang.reflect.Method;
import org.hibernate.property.access.internal.PropertyAccessStrategyFieldImpl;
import org.hibernate.property.access.spi.Getter;
import org.hibernate.property.access.spi.GetterMethodImpl;
import org.hibernate.property.access.spi.PropertyAccess;
import org.hibernate.property.access.spi.PropertyAccessStrategy;
import org.hibernate.property.access.spi.Setter;

/**
 * Hibernate reads a mapped field by its getter and writes the field itself.
 *
 * <p>For the key of a reference in a class whose code may still set the other row ({@code setBuyer(buyer)}): a buyer
 * that is new has no key when it is given, and has one when it is saved, before or after the row that refers to it. The
 * getter answers with the one it has by then, so that is what is compared and stored.
 */
public class ReadByGetter implements PropertyAccessStrategy {

    @Override
    public PropertyAccess buildPropertyAccess(Class<?> type, String name, boolean setterRequired) {
        Setter setter = PropertyAccessStrategyFieldImpl.INSTANCE
                .buildPropertyAccess(type, name, setterRequired)
                .getSetter();
        Getter getter = new GetterMethodImpl(type, name, getterOf(type, name));
        return new PropertyAccess() {
            @Override
            public PropertyAccessStrategy getPropertyAccessStrategy() {
                return ReadByGetter.this;
            }

            @Override
            public Getter getGetter() {
                return getter;
            }

            @Override
            public Setter getSetter() {
                return setter;
            }
        };
    }

    private static Method getterOf(Class<?> type, String name) {
        try {
            return type.getMethod("get" + Character.toUpperCase(name.charAt(0)) + name.substring(1));
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(type.getName() + "." + name + " has no getter to be read by", e);
        }
    }
}
