package com.acme.probe;

import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.Rule;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

/** A project's rule set that takes PUT .../batch and POST .../delete off the controller (rule-dev guide). */
public class NoBatchRules implements CodeRules {

    @Rule(value = "no-batch-endpoints", target = "control", order = 25)
    void noBatch(EntitySpec e) {
        ctx(e).excludeMethod("batchUpdate", "deleteBatch");
    }
}
