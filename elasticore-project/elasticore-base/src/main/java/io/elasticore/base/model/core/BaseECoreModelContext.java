package io.elasticore.base.model.core;

import io.elasticore.base.ECoreModelContext;
import io.elasticore.base.ModelDomain;
import io.elasticore.base.ModelLoader;
import io.elasticore.base.model.DataModelComponent;
import io.elasticore.base.model.ECoreModel;
import io.elasticore.base.model.ModelComponentItems;
import io.elasticore.base.model.ShadowModel;
import io.elasticore.base.model.dto.DataTransfer;
import io.elasticore.base.model.dto.DataTransferAnnotation;
import io.elasticore.base.model.entity.Entity;
import io.elasticore.base.model.entity.EntityAnnotation;
import io.elasticore.base.model.entity.Field;
import io.elasticore.base.model.listener.ModelObjectListener;
import io.elasticore.base.model.loader.ModelLoaderContext;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class BaseECoreModelContext implements ECoreModelContext {


    private ModelDomain defaultModelDomain;
    private Map<String, ModelDomain> modelDomainMap = new HashMap();


    private static Map<String, ModelDomain> STATIC_DOMAIN_MAP = new HashMap();

    private final ModelLoader loader;

    private static BaseECoreModelContext context;

    private static BaseECoreModelContext tmpCtx;

    private ModelLoaderContext modelLoaderContext;

    /**
     * The domain a run works on, where every domain is loaded before the first is written: a type is looked up there
     * first, then in the others. Null where a domain is written before the next is loaded, as the 2.x generator does.
     */
    private static ECoreModel worked;

    /** The names more than one domain of the run has a type of. */
    private static final Set<String> DECLARED_TWICE = new HashSet<String>();

    /** Whether every domain of the run is loaded: the one loaded last is at work no more than another is. */
    private static boolean allLoaded;

    /** A run starts: the domains of an earlier one in this JVM are none of its own. */
    public static synchronized void forgetDomains() {
        STATIC_DOMAIN_MAP.clear();
        worked = null;
        allLoaded = false;
    }

    /** Every domain of the run is loaded: from here a model's own names are looked up from its own domain. */
    public static synchronized void allLoaded() {
        allLoaded = true;
        DECLARED_TWICE.clear();
        DECLARED_TWICE.addAll(declaredTwice());
        for (ModelDomain each : STATIC_DOMAIN_MAP.values()) {
            if (each.getModel() != null) each.getModel().entitiesOfOthers(entitiesOfOthers(each.getModel()));
        }
        for (ModelDomain each : STATIC_DOMAIN_MAP.values()) {
            ECoreModel model = each.getModel();
            if (model != null) model.writtenDomains(WrittenDomains.choicesOf(model, STATIC_DOMAIN_MAP, DECLARED_TWICE));
        }
    }

    /**
     * The names a domain has for a DTO and writes where only an entity can stand - what an entity extends, the type of an
     * entity's field, what a search reads - while another domain has an entity called so: that one is meant.
     */
    private static Set<String> entitiesOfOthers(ECoreModel model) {
        Set<String> asked = new HashSet<String>();
        if (model.getEntityModels() == null || model.getDataTransferModels() == null) return asked;
        ModelComponentItems<Entity> entities = model.getEntityModels().getItems();
        for (int i = 0; i < entities.size(); i++) {
            Entity entity = entities.get(i);
            asked.add(entity.getMetaInfo().getMetaAnnotationValue(EntityAnnotation.META_EXTEND));
            ModelComponentItems<Field> fields = entity.getItems();
            for (int j = 0; j < fields.size(); j++) {
                Field f = fields.get(j);
                if (f.getTypeInfo() != null && !f.hasAnnotation("transient"))
                    asked.add(f.getTypeInfo().getCoreItemType());
            }
        }
        ModelComponentItems<DataTransfer> dtos = model.getDataTransferModels().getItems();
        for (int i = 0; i < dtos.size(); i++)
            asked.add(dtos.get(i).getMetaInfo().getMetaAnnotationValue(DataTransferAnnotation.META_SEARCHABLE_NAME));
        Set<String> out = new HashSet<String>();
        for (String name : asked) {
            if (name == null
                    || model.getEntityModels().findByName(name) != null
                    || model.getDataTransferModels().findByName(name) == null) continue;
            for (ModelDomain other : STATIC_DOMAIN_MAP.values()) {
                ECoreModel theirs = other.getModel();
                if (theirs != null
                        && theirs.getEntityModels() != null
                        && theirs.getEntityModels().findByName(name) != null) out.add(name);
            }
        }
        return out;
    }

    /**
     * A type by the name a model of a domain writes: that domain's own, then another's; shop:Order is the shop's. For what
     * a model says itself - its parent, its template - whichever domain is worked on.
     */
    public static DataModelComponent findFrom(String domainId, String name) {
        int colon = name.indexOf(':');
        // The domain before a name two domains declare has said which is meant, for all of its own domain.
        if (colon >= 0 && DECLARED_TWICE.contains(name.substring(colon + 1).trim())) {
            name = name.substring(colon + 1).trim();
            colon = -1;
        }
        ModelDomain own = STATIC_DOMAIN_MAP.get(colon < 0 ? domainId : name.substring(0, colon));
        DataModelComponent found = own == null || own.getModel() == null
                ? null
                : own.getModel().findModelByName(name.substring(colon + 1));
        if (found != null || context == null) return found;
        if (!allLoaded || colon >= 0) return context.findModelComponent(name);
        String written =
                own == null || own.getModel() == null ? null : own.getModel().writtenDomain(name);
        if (written != null) return STATIC_DOMAIN_MAP.get(written).getModel().findModelByName(name);
        for (String each : byName(STATIC_DOMAIN_MAP.keySet())) {
            ECoreModel model = STATIC_DOMAIN_MAP.get(each).getModel();
            found = model == null ? null : model.findModelByName(name);
            if (found != null) return found;
        }
        return null;
    }

    /**
     * The DTO a type has by its name, AddressDTO of Address, for the domain at work; null for none. Where another domain
     * has an Address of its own, its AddressDTO is of that one, and none of this Address.
     */
    public static DataTransfer dtoOf(String type) {
        if (context == null || type == null) return null;
        DataTransfer dto = context.findModelComponent(type + "DTO", DataTransfer.class);
        if (dto == null || !allLoaded || !DECLARED_TWICE.contains(type)) return dto;
        DataModelComponent meant = context.findModelComponent(type);
        ModelDomain home = STATIC_DOMAIN_MAP.get(dto.getIdentity().getDomainId());
        DataModelComponent its =
                home == null || home.getModel() == null ? null : home.getModel().findModelByName(type);
        return its == null || its.equals(meant) ? dto : null;
    }

    /**
     * A name that writes its domain - a @template's oycrm:OyShared: that domain's model of the name, also where this
     * domain has a type of the name too. A DTO copies the fields of the model named, and the list it carries is checked
     * against the same model (ForcedRefCheck.modelNamed). A type those fields have is the one the DTO's own domain means
     * by its name (WrittenDomains says where that is another one). Any other name is findFrom's.
     */
    public static DataModelComponent namedFrom(String domainId, String name) {
        int colon = name.indexOf(':');
        if (colon <= 0) return findFrom(domainId, name);
        ModelDomain named = STATIC_DOMAIN_MAP.get(name.substring(0, colon).trim());
        DataModelComponent found = named == null || named.getModel() == null
                ? null
                : named.getModel().findModelByName(name.substring(colon + 1).trim());
        return found != null ? found : findFrom(domainId, name);
    }

    /**
     * Whether a domain means this type of another one by its name: it has none of that name itself, and of the others that
     * have one it takes the first, for everything it asks of the type. The one place that says which of two is meant.
     */
    public static boolean means(ECoreModel own, DataModelComponent type) {
        String name = type.getIdentity().getName();
        DataModelComponent found = own.findModelByName(name);
        if (found == null && allLoaded && !DECLARED_TWICE.contains(name)) return true;
        if (found == null) found = findFrom(own.getInternalDomainName(), name);
        return found == null || found.equals(type);
    }

    /** The domain whose type a model means by a name; null where there is none. */
    static String homeOf(ECoreModel own, String name) {
        DataModelComponent found = findFrom(own.getInternalDomainName(), name);
        return found == null ? null : found.getIdentity().getDomainId();
    }

    /**
     * The domain whose type 3.1.0-rc5 took for a domain that has none of its own: that of the domain loaded last, and
     * where it has none the first of the map.
     */
    static String tookBefore(String name) {
        ModelDomain last = context == null ? null : context.getDomain();
        if (last != null && last.getModel() != null && last.getModel().findModelByName(name) != null) {
            return last.getModel().getInternalDomainName();
        }
        for (Map.Entry<String, ModelDomain> each : STATIC_DOMAIN_MAP.entrySet()) {
            ECoreModel model = each.getValue().getModel();
            if (model != null && model.findModelByName(name) != null) return each.getKey();
        }
        return null;
    }

    /** What the build says of the domains written before types, and of a type that is another domain's than it was. */
    public static List<String> writtenDomainWarnings(List<String> loaded) {
        List<String> out = new java.util.ArrayList<String>();
        if (!allLoaded) return out;
        for (String each : byName(STATIC_DOMAIN_MAP.keySet())) {
            ECoreModel model = STATIC_DOMAIN_MAP.get(each).getModel();
            if (model != null)
                out.addAll(WrittenDomains.warnings(each, model, STATIC_DOMAIN_MAP, DECLARED_TWICE, loaded));
        }
        return out;
    }

    /** Of these domains, which have a type of one name each, the one a domain without it takes the type of. */
    public static String firstOf(java.util.Collection<String> domains) {
        for (String each : byName(STATIC_DOMAIN_MAP.keySet())) if (domains.contains(each)) return each;
        return null;
    }

    /**
     * The domains in the order of their names, where each is loaded. The map's own order turns when somebody adds a
     * domain, and a third domain's column would go over to the values of another type.
     */
    private static List<String> byName(java.util.Collection<String> domains) {
        List<String> out = new java.util.ArrayList<String>(domains);
        if (allLoaded) java.util.Collections.sort(out);
        return out;
    }

    private static void addNames(Set<String> names, ModelComponentItems<? extends DataModelComponent> items) {
        for (int i = 0; i < items.size(); i++)
            names.add(items.get(i).getIdentity().getName());
    }

    /** The names more than one domain has a type of. */
    private static Set<String> declaredTwice() {
        Set<String> once = new HashSet<String>();
        Set<String> twice = new HashSet<String>();
        for (ModelDomain each : STATIC_DOMAIN_MAP.values()) {
            ECoreModel model = each.getModel();
            if (model == null) continue;
            Set<String> names = new HashSet<String>();
            if (model.getEntityModels() != null)
                addNames(names, model.getEntityModels().getItems());
            if (model.getDataTransferModels() != null)
                addNames(names, model.getDataTransferModels().getItems());
            if (model.getEnumModels() != null)
                addNames(names, model.getEnumModels().getItems());
            for (String name : names) if (!once.add(name)) twice.add(name);
        }
        return twice;
    }

    /** Whether every domain was loaded before the first is written: a run of the rule engine. */
    public static boolean isAllLoaded() {
        return allLoaded;
    }

    /** Says which domain is worked on from here; null for none. */
    public static synchronized void workOn(ECoreModel model) {
        worked = model;
    }

    /** What is worked out with a domain at work, whichever one it was before, which it is again after. */
    public static <T> T workingOn(ECoreModel model, java.util.function.Supplier<T> what) {
        ECoreModel before = worked;
        workOn(model);
        try {
            return what.get();
        } finally {
            workOn(before);
        }
    }

    /** The model asked first: the one worked on, for the context the run asks; a context of one domain asks that. */
    private ECoreModel first() {
        if (worked != null && allLoaded && equals(context)) return worked;
        ModelDomain own = getDomain();
        return own == null ? null : own.getModel();
    }

    private BaseECoreModelContext(ModelLoader loader) {
        this.loader = loader;
    }

    public boolean load() {

        modelDomainMap.clear();
        defaultModelDomain = null;

        List<String> domainNameList = this.loader.getDomainNameList();
        for (String domainNm : domainNameList) {

            ModelObjectListener.getInstance().clear();

            modelLoaderContext = this.loader.getModelLoaderContext(domainNm);

            if(modelLoaderContext==null)
                continue;

            ECoreModel model = this.loader.load(modelLoaderContext);
            if(model==null)
                continue;

            ModelDomain modelDomain = BaseModelDomain.newInstance(domainNm, model);
            String configDomainNm = modelDomain.getModel().getConfigDomainName();
            if(configDomainNm!=null){
                domainNm = configDomainNm;
            }
            modelDomainMap.put(domainNm, modelDomain);

            STATIC_DOMAIN_MAP.put(domainNm, modelDomain);

            if (defaultModelDomain == null) {
                defaultModelDomain = modelDomain;
            }
        }
        if(defaultModelDomain==null)
            return false;
        else
            return true;
    }

    public synchronized static ECoreModelContext getContext(ModelLoader loader) {
        loader.getDomainNameList().forEach(name -> {
            RelationshipManager.clear(name);
            //ConsoleLog.print("clear releation: "+name);
        });

        worked = null;
        allLoaded = false;
        tmpCtx = new BaseECoreModelContext(loader);
        if(tmpCtx.load()) {
            context = tmpCtx;
            return tmpCtx;
        }
        return null;
    }

    public ModelLoaderContext getModelLoaderContext() {
        return this.modelLoaderContext;
    }

    public synchronized static ECoreModelContext getContext() {
        return context;
    }


    public synchronized static ECoreModelContext getTempContext() {
        return tmpCtx;
    }


    @Override
    public String[] getInternalDomainNames() {
        return modelDomainMap.keySet().toArray(new String[0]);
    }

    public String[] getAllDomainNames() {
        String[] allDomainNames  = STATIC_DOMAIN_MAP.keySet().toArray(new String[0]);
        String domainId = null;
        ModelDomain modelDomain = getDomain();
        ECoreModel first = first();
        for (Map.Entry<String, ModelDomain> each : STATIC_DOMAIN_MAP.entrySet()) {
            if (first != null
                    && first.equals(worked)
                    && first.equals(each.getValue().getModel())) domainId = each.getKey();
        }
        if (domainId == null && modelDomain != null) domainId = modelDomain.getName();

        String domainName = domainId;

        String[] sortedDomainNames = Arrays.stream(allDomainNames)
                .sorted((d1, d2) -> {
                    if (d1.equals(domainName)) return -1;
                    if (d2.equals(domainName)) return 1;
                    return 0;
                })
                .toArray(String[]::new);

        return sortedDomainNames;
    }

    @Override
    public ModelDomain getDomain() {
        return defaultModelDomain;
    }

    @Override
    public ModelDomain getDomain(String name) {
        return STATIC_DOMAIN_MAP.get(name);
    }


    /**
     *
     * @param domainId
     * @param modelName
     * @return
     */
    public DataModelComponent findModelComponent(String domainId, String modelName) {
        try {
            return getDomain(domainId).getModel().findModelByName(modelName);
        }catch (NullPointerException npe) {}
        return null;
    }


    @Override
    public DataModelComponent findModelComponent(String domainId, String modelName, boolean isSearchOtherDdomain) {
        if (isSearchOtherDdomain && allLoaded) return findFrom(domainId, modelName);
        if(isSearchOtherDdomain) {
            ECoreModelContext context = BaseECoreModelContext.getContext();

            String[] allDomainNames = context.getAllDomainNames();

            List<String> sortedDomainNames = Arrays.stream(allDomainNames)
                    .sorted((d1, d2) -> {
                        if (d1.equals(domainId)) return -1; // domainId comes first
                        if (d2.equals(domainId)) return 1;
                        return 0;
                    }).collect(Collectors.toList());

            for(String domainName: sortedDomainNames) {
                DataModelComponent modelComponent = findModelComponent(domainName, modelName);
                if(modelComponent!=null)
                    return modelComponent;
            }

        }else {
            return  findModelComponent(domainId, modelName);
        }
        return null;
    }

    public static ShadowModel findShadowModelByName(String modelName) {
        for(String domainNm : getContext().getAllDomainNames()) {
            ShadowModel shadowModel = getContext().getDomain(domainNm).getModel().getShadowModel(modelName);
            if(shadowModel!=null) {
                return shadowModel;
            }
        }
        return null;
    }

    /**
     *
     * @param modelName
     * @return
     */
    public ShadowModel findShadowModel(String modelName) {
        DataModelComponent component= findModelComponent(modelName);
        return this.getDomain(component.getIdentity().getDomainId()).getModel().getShadowModel(modelName);
    }

    /**
     *
     * @param modelName
     * @return
     */
    public DataModelComponent findModelComponent(String modelName) {
        // ex)  common:Autye
        String[] items = modelName.split(":");
        if (allLoaded && items.length == 2 && DECLARED_TWICE.contains(items[1].trim()))
            items = new String[] {items[1].trim()};
        modelName = items.length == 1 ? items[0] : modelName;
        if(items.length==2) {

            return findModelComponent(items[0], items[1]);
        }
        else if(items.length==1) {
            try {
                DataModelComponent modelByName = null;
                try {
                    ECoreModel model = first();
                    modelByName = model.findModelByName(modelName);
                }catch (NullPointerException npe) {
                    npe.printStackTrace();
                }

                if (modelByName == null && allLoaded && first() != null)
                    return findFrom(first().getInternalDomainName(), modelName);

                if (modelByName == null) {

                    for (String domainName : getAllDomainNames()) {
                        DataModelComponent modelByName1 = getDomain(domainName).getModel().findModelByName(modelName);
                        if (modelByName1 != null)
                            return modelByName1;
                    }
                }
                else
                    return modelByName;
            }catch (NullPointerException npe) {
                npe.printStackTrace();
            }
        }
        return null;
    }


    /**
     * Finds and returns a DataModelComponent by model name and type.
     * If the type is provided, the result is cast to the specified type.
     * Returns null if the model is not found or the cast is not valid.
     *
     * @param modelName the name of the model to find
     * @param type the class type to cast the result to
     * @param <T> the generic type
     * @return the casted DataModelComponent if found and type matches; otherwise, null
     */
    public <T> T findModelComponent(String modelName, Class<T> type) {
        DataModelComponent modelComponent = findModelComponent(modelName);
        // Asked for as a DTO, a name the domain has for one is that one, also where it means another's entity
        // elsewhere.
        ECoreModel own = allLoaded && DataTransfer.class.equals(type) ? first() : null;
        if (own != null && own.meansAnothersEntity(modelName))
            modelComponent = own.getDataTransferModels().findByName(modelName);

        // Validate and cast the result
        if (modelComponent != null && type.isInstance(modelComponent)) {
            return type.cast(modelComponent);
        }
        return null;
    }
}
