package io.elasticore.base.model.dto;


import io.elasticore.base.model.*;
import io.elasticore.base.model.core.*;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.util.StringUtils;
import lombok.Getter;

@Getter
public class DataTransfer extends AbstractDataModel implements MetaInfoModel,DataModelComponent {

    private final MetaInfo metaInfo;
    private ModelComponentItems<Field> items;
    private final Items<Field> orgItems;

    private DataTransfer(ComponentIdentity id, Items<Field> items, MetaInfo metaInfo) {
        super(id);

        this.orgItems = items;
        this.items = new BaseModelComponentItem(items);

        if(metaInfo==null)
            this.metaInfo = MetaInfo.createEmpty();
        else
            this.metaInfo = metaInfo;


        this.setRelationModel();
    }

    /** The DTO an entity makes of this name, which this one, declared by hand, stands in for. */
    private DataTransfer replaced;

    private boolean ownFieldsAlone;

    /** This DTO is declared by hand and wins over the one an entity makes of the same name. */
    public void replaces(DataTransfer made) {
        if (replaced == null) replaced = made;
    }

    /**
     * Ties a DTO declared by hand without saying of what to the entity whose own DTO it replaces, as 2.x does: the
     * mapper maps it, and with search the service searches by it. Its fields stay the ones it declares.
     */
    public void standInForTheReplaced(boolean search) {
        if (replaced == null || metaInfo.getMetaAnnotationMap() == null) return;
        if (metaInfo.hasMetaAnnotation(
                DataTransferAnnotation.META_TEMPLATE,
                DataTransferAnnotation.META_SEARCHABLE,
                DataTransferAnnotation.META_SEARCH_RESULT)) return;
        String word = replaced.getMetaInfo().hasMetaAnnotation(DataTransferAnnotation.META_TEMPLATE)
                ? DataTransferAnnotation.META_TEMPLATE
                : DataTransferAnnotation.META_SEARCHABLE;
        io.elasticore.base.model.core.Annotation of = replaced.getMetaInfo().getMetaAnnotation(word);
        if (of == null || (!search && DataTransferAnnotation.META_SEARCHABLE.equals(word))) return;
        metaInfo.getMetaAnnotationMap().put(word, of);
        ownFieldsAlone = true;
    }

    /** Whether its tie to the entity is that of the DTO it replaces, not one it declares. */
    public boolean standsIn() {
        return ownFieldsAlone;
    }

    @Override
    protected boolean takesFieldsOfItsEntity() {
        return !ownFieldsAlone;
    }

    public void addField(Field field) {
        this.orgItems.addItem(field);
        this.items = new BaseModelComponentItem(orgItems);

    }

    public static DataTransfer create(String domainId, String name, Items<Field> items, MetaInfo metaInfo) {
        BaseComponentIdentity identity = BaseComponentIdentity.create(ComponentType.DTO, domainId, name);
        return new DataTransfer(identity, items, metaInfo);
    }


    public ModelComponentItems<Field> getItems() {
        if(!this.items.hasNext())
            this.items = new BaseModelComponentItem(orgItems);
        return this.items;
    }


    public MetaInfo getMeta() {
        return metaInfo;
    }


    public String findFieldName(String fieldName) {

        Field f = this.items.findByName(fieldName);

        if (f == null) return null;


        return f.getName();
    }

}
