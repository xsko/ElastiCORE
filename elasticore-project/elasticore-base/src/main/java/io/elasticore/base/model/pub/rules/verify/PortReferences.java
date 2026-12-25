package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.core.BaseECoreModelContext;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.PortSpec;
import io.elasticore.base.model.pub.rules.base.ReferenceInValue;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The relations the bodies of an HTTP port reach, and what goes out of the row each refers to.
 *
 * <p>A body is a request: an entity a port sends goes out with its own fields, and with the rows that are its own - the
 * members of its aggregate, which it holds in a list or alone. A row it refers to is not a part of the request: of that
 * its key and its plain fields go out ({@link ReferenceInValue}), in JSON, in a form and in the parts of a multipart body.
 */
final class PortReferences {

    private static final Pattern TYPE = Pattern.compile("[A-Z]\\w*");

    private final PortSpec port;
    private final Set<String> seen = new HashSet<String>();

    /** From the body down to the entity that is read: none of them is again a part of what it holds. */
    private final Deque<String> path = new ArrayDeque<String>();

    private PortReferences(PortSpec port) {
        this.port = port;
    }

    static void find(PortSpec port) {
        if (!"http".equals(port.protocol())) return;
        PortReferences references = new PortReferences(port);
        for (PortSpec.Operation op : port.operations()) {
            // The object of a GET is its query, which holds no object.
            if (op.httpMethod() == null || "GET".equalsIgnoreCase(op.httpMethod())) continue;
            for (String[] param : op.params()) {
                Matcher type = TYPE.matcher(PortSpec.Operation.typeOf(param));
                while (type.find()) references.read(type.group());
            }
        }
    }

    private void read(String type) {
        if (type == null || !seen.add(type)) return;
        Entity entity = SpecFactory.globalEntity(type);
        DataTransfer dto = entity == null ? dtoNamed(type) : null;
        ListMap<String, Field> fields =
                entity != null ? entity.getAllFieldListMap() : dto == null ? null : dto.getAllFieldListMap();
        if (fields == null) return;
        path.push(type);
        for (Field f : fields.getList()) {
            if (f.getTypeInfo() == null || f.getTypeInfo().isBaseType()) continue;
            if (entity != null) heldBy(entity, f);
            else heldBy(dto, f);
        }
        path.pop();
        if (entity != null) for (Entity below : SpecFactory.entitiesBelow(entity)) read(nameOf(below));
    }

    private void heldBy(Entity entity, Field f) {
        String type = f.getTypeInfo().getCoreItemType();
        Entity row = SpecFactory.globalEntity(type);
        if (row == null || isValue(row) || isOwn(entity, f, row)) read(type);
        else refer(nameOf(entity), f, row, isValue(entity));
    }

    /** A DTO holds no entity, but for the relation a search DTO compares with. */
    private void heldBy(DataTransfer dto, Field f) {
        for (String alias : new String[] {"dtotype", "dtype", "dto"}) {
            String declared = f.getAnnotationValue(alias);
            if (declared == null) continue;
            Matcher type = TYPE.matcher(declared);
            while (type.find()) read(type.group());
        }
        Entity row = SpecFactory.globalEntity(f.getTypeInfo().getCoreItemType());
        if (row == null || isValue(row)) read(f.getTypeInfo().getCoreItemType());
        else if (dto.getMetaInfo().hasMetaAnnotation(DataTransferAnnotation.META_SEARCHABLE)
                && !f.getTypeInfo().isList()) refer(dto.getIdentity().getName(), f, row, false);
    }

    private void refer(String holder, Field f, Entity row, boolean inValue) {
        port.reference(holder, f.getName(), ReferenceInValue.keyNames(row), ReferenceInValue.names(row), inValue);
    }

    /** Whether the row is a member of the entity's aggregate that the entity holds, and not one it points at. */
    private boolean isOwn(Entity entity, Field f, Entity row) {
        String root = aggregateOf(row);
        if (root == null || !inAggregate(entity, root)) return false;
        if (f.getTypeInfo().isList()) return !f.hasAnnotation("manytomany");
        return f.hasAnnotation("onetoone") && !path.contains(nameOf(row));
    }

    /** Whether the entity, or a class above it, whose members it has too, is the root or a member of its aggregate. */
    private static boolean inAggregate(Entity entity, String root) {
        Set<String> chain = new HashSet<String>();
        for (Entity x = entity; x != null && chain.add(nameOf(x)); x = SpecFactory.entityAbove(x)) {
            if (root.equals(nameOf(x)) || root.equals(aggregateOf(x))) return true;
        }
        return false;
    }

    private static String aggregateOf(Entity entity) {
        ECoreModel model = SpecFactory.modelOf(nameOf(entity));
        return model == null ? null : SpecFactory.aggregateOfModel(nameOf(entity), model);
    }

    private static boolean isValue(Entity entity) {
        return entity.getMetaInfo().hasMetaAnnotation("embeddable");
    }

    private static String nameOf(Entity entity) {
        return entity.getIdentity().getName();
    }

    private static DataTransfer dtoNamed(String type) {
        ECoreModelContext context = BaseECoreModelContext.getContext();
        return context == null ? null : context.findModelComponent(type, DataTransfer.class);
    }
}
