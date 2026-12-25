package io.elasticore.base.model.pub.rules.verify;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** A test that takes longer than a pull request can wait: it runs in the nightly job, and where ELCORE_NIGHTLY=true. */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@EnabledIfEnvironmentVariable(
        named = "ELCORE_NIGHTLY",
        matches = "true",
        disabledReason = "it runs at night; ELCORE_NIGHTLY=true runs it here")
@interface Nightly {}
