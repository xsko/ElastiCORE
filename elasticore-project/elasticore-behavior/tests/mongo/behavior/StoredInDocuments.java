package behavior;

import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.mapping.context.MappingContext;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexDefinition;
import org.springframework.data.mongodb.core.index.IndexResolver;
import org.springframework.data.mongodb.core.mapping.MongoPersistentEntity;
import org.springframework.data.mongodb.core.mapping.MongoPersistentProperty;
import org.springframework.stereotype.Component;

/** The collections of MongoDB: the key is {@code _id}, and an order holds its lines. */
@Component
class StoredInDocuments implements Stored {

    private final MongoTemplate mongo;

    StoredInDocuments(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Map<String, Object> row(String table, String keyField, Object key) {
        Document found = mongo.getCollection(table).find(Filters.eq("_id", key)).first();
        return found == null ? null : byField(found, keyField);
    }

    @Override
    public Object named(String table, String keyField, Object key, String name) {
        Document found = mongo.getCollection(table).find(Filters.eq("_id", key)).first();
        return found == null ? null : found.get(name);
    }

    @Override
    public void makeIndexes(String table) {
        MappingContext<? extends MongoPersistentEntity<?>, MongoPersistentProperty> context =
                mongo.getConverter().getMappingContext();
        IndexResolver resolver = IndexResolver.create(context);
        for (MongoPersistentEntity<?> entity : context.getPersistentEntities()) {
            if (!entity.isAnnotationPresent(org.springframework.data.mongodb.core.mapping.Document.class)) continue;
            if (!entity.getCollection().equals(table)) continue;
            for (IndexDefinition index : resolver.resolveIndexFor(entity.getTypeInformation()))
                mongo.indexOps(table).createIndex(index);
        }
    }

    @Override
    public void set(String table, String keyField, Object key, String part, Object value) {
        long rows = mongo.getCollection(table)
                .updateOne(Filters.eq("_id", key), Updates.set(part, value))
                .getMatchedCount();
        if (rows != 1) throw new AssertionError(rows + " documents of " + table + " for " + key);
    }

    @Override
    public List<Map<String, Object>> valuesOf(String table, String keyField, Object key, String list) {
        Document root = mongo.getCollection(table).find(Filters.eq("_id", key)).first();
        return new ArrayList<>(root.getList(list, Document.class, new ArrayList<Document>()));
    }

    @Override
    public List<Map<String, Object>> linesOf(Object orderId) {
        return members("orders", orderId, "lines", "lineId");
    }

    @Override
    public List<Map<String, Object>> stepsOf(Object planNo) {
        return members("plan", planNo, "steps", "stepNo");
    }

    @Override
    public Map<String, Object> memberOf(String rootTable, Object rootKey, String list, String table, String keyField, Object key) {
        for (Map<String, Object> member : members(rootTable, rootKey, list, keyField)) {
            if (key.equals(member.get(keyField))) return member;
        }
        return null;
    }

    private List<Map<String, Object>> members(String collection, Object key, String list, String memberKey) {
        List<Map<String, Object>> out = new ArrayList<>();
        Document root = mongo.getCollection(collection).find(Filters.eq("_id", key)).first();
        if (root == null) return out;
        if (root.get(list) instanceof Document one) {
            out.add(byField(one, memberKey));
            return out;
        }
        for (Document d : root.getList(list, Document.class, new ArrayList<Document>())) out.add(byField(d, memberKey));
        return out;
    }

    private static Map<String, Object> byField(Document d, String keyField) {
        Map<String, Object> out = new LinkedHashMap<>(d);
        if (out.containsKey("_id")) out.put(keyField, out.remove("_id"));
        return out;
    }
}
