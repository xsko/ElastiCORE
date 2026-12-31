package io.elasticore.base.model.pub.rules.base;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ConstantParam;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.port.Port;
import io.elasticore.base.model.pub.rules.RulesConfig;
import java.beans.Introspector;
import java.util.HashSet;
import java.util.Set;

/**
 * The Spring bean names of what is generated for a port. Spring calls a bean by its class without the package, so two
 * domains with a port of one name gave it two beans of one name, and the application did not start. Those beans get
 * their class's full name, as the port runtime registers such ports; every other bean keeps Spring's name, and its
 * annotation is written as before.
 */
public final class SharedPortNames {

    private SharedPortNames() {}

    /** The value of the bean's annotation - {@code ("com.acme.shop.ListPortAdapter")} - or nothing for Spring's own name. */
    public static String annotationValue(String packageName, String portName, String suffix, boolean shared) {
        return shared ? "(\"" + packageName + "." + portName + suffix + "\")" : "";
    }

    /** Whether two domains have a database port of this name that runs on MyBatis. */
    public static boolean ofMyBatis(String portName) {
        Set<String> packages = new HashSet<String>();
        for (ECoreModel model : models()) {
            if (!RulesConfig.mybatis(String.valueOf(model.getConfig("mode", "jpa")))) continue;
            if (model.getNamespace("port") == null || !has(model, portName, "dbms", null)) continue;
            String pkg = model.getNamespace("persistence");
            packages.add(pkg == null || pkg.isEmpty() ? model.getNamespace("repository") : pkg);
        }
        return packages.size() > 1;
    }

    /** Whether two domains have a gRPC port of this name with this side, {@code server} or {@code client}. */
    public static boolean ofGrpc(String portName, String side) {
        Set<String> packages = new HashSet<String>();
        for (ECoreModel model : models()) {
            String pkg = model.getNamespace(ConstantParam.KEYNAME_PROTO);
            // Two in one package are one class, not two beans.
            if (pkg != null && has(model, portName, "proto", side)) packages.add(pkg);
        }
        return packages.size() > 1;
    }

    private static boolean has(ECoreModel model, String portName, String type, String side) {
        if (model.getPortModels() == null) return false;
        String bean = Introspector.decapitalize(portName);
        ModelComponentItems<Port> ports = model.getPortModels().getItems();
        for (int i = 0; i < ports.size(); i++) {
            Port port = ports.get(i);
            if ((side != null || port.getItems().size() > 0)
                    && bean.equals(Introspector.decapitalize(port.getIdentity().getName()))
                    && type.equalsIgnoreCase(port.getMetaInfo().getMetaAnnotationValue("type"))
                    && (side == null || port.getMetaInfo().hasMetaAnnotation(side))) return true;
        }
        return false;
    }

    private static Set<ECoreModel> models() {
        Set<ECoreModel> models = new HashSet<ECoreModel>();
        ECoreModelContext context = BaseECoreModelContext.getContext();
        if (context == null) return models;
        for (String domain : context.getAllDomainNames()) {
            if (context.getDomain(domain) != null && context.getDomain(domain).getModel() != null) {
                models.add(context.getDomain(domain).getModel());
            }
        }
        return models;
    }
}
