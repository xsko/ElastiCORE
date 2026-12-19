package io.elasticore.base.model.pub.jpa;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.ModelDomain;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.core.ListMap;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.entity.TypeInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The DTOs some DTO field holds as a list - infos: List&lt;BusinessInfo&gt; @dtype(List&lt;BusinessInfoDTO&gt;) - which
 * the mapper converts through to&lt;X&gt;List. Shared by the 2.x publisher and the rule engine, so both decide alike.
 *
 * <p>2.x writes no list methods for an @embeddable, and still wrote the call for such a field: the mapper did not
 * compile (issue 475). An @embeddable's DTO named here keeps its list methods.
 */
public final class ListMappedDtos {

    private ListMappedDtos() {}

    /** The names, over every domain the context has loaded. */
    public static Set<String> of(ECoreModelContext ctx) {
        List<ECoreModel> models = new ArrayList<ECoreModel>();
        if (ctx != null) {
            for (String domainName : ctx.getAllDomainNames()) {
                ModelDomain domain = ctx.getDomain(domainName);
                if (domain != null && domain.getModel() != null) models.add(domain.getModel());
            }
        }
        return of(models);
    }

    /** The names, over the models given. */
    public static Set<String> of(Iterable<ECoreModel> models) {
        Set<String> names = new HashSet<String>();
        if (models == null) return names;
        for (ECoreModel model : models) {
            if (model == null || model.getDataTransferModels() == null) continue;
            ModelComponentItems<DataTransfer> dtos =
                    model.getDataTransferModels().getItems();
            for (int i = 0; i < dtos.size(); i++) {
                ListMap<String, Field> fields = dtos.get(i).getAllFieldListMap();
                if (fields == null) continue;
                for (Field f : fields.getList()) {
                    String item = listItem(f);
                    if (item != null) names.add(item);
                }
            }
        }
        return names;
    }

    /** The item type of a field held as a list - its @dtype's when it declares one - or null. */
    private static String listItem(Field f) {
        String declared = f.getAnnotationValue(EntityAnnotation.DTO_TYPE);
        if (declared != null && !declared.trim().isEmpty()) {
            String type = declared.trim();
            return TypeInfo.isList(type) ? TypeInfo.getParameterTypeName(type).trim() : null;
        }
        TypeInfo info = f.getTypeInfo();
        return info != null && info.isList() ? info.getCoreItemType() : null;
    }
}
