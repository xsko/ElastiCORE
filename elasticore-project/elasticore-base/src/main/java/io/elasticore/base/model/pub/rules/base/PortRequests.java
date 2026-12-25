package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.port.Port;
import io.elasticore.base.model.pub.rules.verify.SpecFactory;
import io.elasticore.base.model.repo.Method;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Which ports send a DTO in a request. A DTO writes itself alike wherever it becomes JSON, so what it leaves out of the
 * answers, or masks in them, it leaves out of or masks in a request too - which says what the value is.
 */
final class PortRequests {

    private PortRequests() {}

    /** The ports with the DTO as a parameter, or in one - each as domain.Port. */
    static List<String> sending(String dtoName) {
        return sending(dtoName, false);
    }

    /** Those of them written as Spring's HTTP clients (httpPort: spring), whose requests the application's JSON writes. */
    static List<String> sendingThroughSpring(String dtoName) {
        return sending(dtoName, true);
    }

    private static List<String> sending(String dtoName, boolean springAlone) {
        List<String> out = new ArrayList<String>();
        ECoreModelContext context = JsonViews.loaded();
        if (context == null) return out;
        // The domain at work first, whose DTO it is; a port of another one with a DTO of that name sends that one.
        String own = context.getAllDomainNames()[0];
        for (String domain : context.getAllDomainNames()) {
            ECoreModel model = context.getDomain(domain).getModel();
            if (model == null || model.getPortModels() == null) continue;
            if (!domain.equals(own) && model.findModelByName(dtoName) != null) continue;
            if (springAlone && !SpecFactory.springHttpPorts(model)) continue;
            ModelComponentItems<Port> ports = model.getPortModels().getItems();
            for (int i = 0; i < ports.size(); i++) {
                if (sends(ports.get(i), dtoName, context)) {
                    out.add(domain + "." + ports.get(i).getIdentity().getName());
                }
            }
        }
        return out;
    }

    private static boolean sends(Port port, String dtoName, ECoreModelContext context) {
        ModelComponentItems<Method> methods = port.getItems();
        for (int i = 0; methods != null && i < methods.size(); i++) {
            if (methods.get(i).getParams() == null) continue;
            for (Field param : methods.get(i).getParams().getItemList()) {
                if (holds(JsonViews.carriedType(param), dtoName, context, new HashSet<String>())) return true;
            }
        }
        return false;
    }

    private static boolean holds(String type, String dtoName, ECoreModelContext context, Set<String> seen) {
        if (type == null || !seen.add(type)) return false;
        if (type.equals(dtoName)) return true;
        DataTransfer dto = context.findModelComponent(type, DataTransfer.class);
        ListMap<String, Field> fields = dto == null ? null : dto.getAllFieldListMap();
        if (fields == null) return false;
        for (Field f : fields.getList()) {
            if (holds(JsonViews.carriedType(f), dtoName, context, seen)) return true;
        }
        return false;
    }
}
