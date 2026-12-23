package io.elasticore.springboot3.validation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the list of a generated DTO whose entries are an aggregate's members, matched with the ones it holds by their
 * key: an entry that names one changes it, any other is a new member.
 *
 * {@link BeanValidation#validatePresent} reads it: such an entry is checked for what it sends, like the root itself -
 * a required value left out stays as it is stored. Which entries are new is only known to the mapper, which checks
 * those whole.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface MembersByKey {}
