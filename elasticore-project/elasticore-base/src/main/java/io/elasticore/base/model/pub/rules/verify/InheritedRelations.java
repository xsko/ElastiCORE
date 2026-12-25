package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.Annotation;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.pub.rules.RulesConfig;
import io.elasticore.base.util.StringUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A relation an entity takes over from a class it extends is in the DTO generated for the entity, as its own are.
 *
 * <pre>
 *   Handed:  meta: entity @abstract          goods: Goods @ManyToOne
 *   Parcel:  meta: entity @expose(20) @extend(Handed)
 * </pre>
 *
 * The loader puts the relations of an entity into its DTO as it reads the entity (DataTransferModelLoader), when the
 * class above may be in a file that is not read yet: of what comes from there the DTO had the plain fields alone, those
 * its @template gives it. The API took no goods of a parcel, and stored none, with a 200. Done here once every model is
 * loaded and its references are held as the rules hold them (IdReferences), before a spec is built, so each artifact
 * reads the same DTO. Not for the 2.x-compatible output, which writes what 2.x does.
 */
final class InheritedRelations {

    /**
     * On such a relation where a search has compared the whole row since 3.0 ({@code {"buyer": {"buyerId": 2}}}, over JPA):
     * it stays in the search DTO beside the key, or a request that sends it would find every row.
     */
    static final String COMPARED_WHOLE = "comparedwhole";

    private InheritedRelations() {}

    /**
     * Writes them into the DTOs of the model; a second call finds nothing left to do.
     *
     * @param store JPA's search compares a row with a row: the whole relation, which it has, stays in the search DTO.
     *     MyBatis stores none in a value object (MyBatisSql.isReferenceFromAbove), so the DTO of one gets none.
     */
    static void apply(ECoreModel model, RulesConfig.Persistence store) {
        boolean jpa = store == RulesConfig.Persistence.JPA;
        if (model.getDataTransferModels() == null) return;
        ModelComponentItems<DataTransfer> dtos = model.getDataTransferModels().getItems();
        List<DataTransfer> generated = new ArrayList<DataTransfer>();
        for (int i = 0; i < dtos.size(); i++) {
            // The loader writes them as entities still: entity @dto @template(Parcel).
            if ("entity".equals(dtos.get(i).getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_TYPE)))
                generated.add(dtos.get(i));
        }
        for (DataTransfer dto : generated) {
            Entity entity = SpecFactory.shownBy(dto, model);
            ListMap<String, Field> all = entity == null ? null : entity.getAllFieldListMap();
            if (all == null) continue;
            if (store == RulesConfig.Persistence.MYBATIS && entity.getMetaInfo().hasMetaAnnotation("embeddable"))
                continue;
            for (Field f : all.getList()) {
                if (entity.getItems().findByName(f.getName()) == null
                        && dto.getItems().findByName(f.getName()) == null) carry(dto, f, model, jpa);
            }
        }
    }

    private static void carry(DataTransfer dto, Field f, ECoreModel model, boolean jpa) {
        if (f.getTypeInfo().isBaseType()) return;
        boolean list = f.getTypeInfo().isList();
        String held = f.getAnnotationValue(EntityAnnotation.DTO_TYPE);
        if (list && !StringUtils.hasValue(held)) return;
        Entity target = SortablePaths.entityNamed(
                list ? f.getTypeInfo().getCoreItemType() : f.getTypeInfo().getDefaultTypeName(), model);
        if (target == null || target.getMetaInfo().hasMetaAnnotation("embeddable")) return;

        Map<String, Annotation> annotations = new HashMap<String, Annotation>(f.getAnnotationMap());
        annotations.put(EntityAnnotation.META_DEFERRED, Annotation.create(EntityAnnotation.META_DEFERRED));
        // Not with a bare @search, whose text condition a row never had: that did not compile.
        boolean text = f.hasAnnotation("search") && !StringUtils.hasValue(f.getAnnotationValue("search"));
        if (jpa && !list && !text) annotations.put(COMPARED_WHOLE, Annotation.create(COMPARED_WHOLE));
        Field relation = Field.builder()
                .name(f.getName())
                .parentMetaInfo(dto.getMetaInfo())
                .type(list ? held : f.getTypeInfo().getDefaultTypeName())
                .annotationMap(annotations)
                .build();
        // Into the search DTO as well: the loader hands both one list of fields.
        dto.addField(relation);
    }
}
