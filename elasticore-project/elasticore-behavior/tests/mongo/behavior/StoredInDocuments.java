package behavior;

import com.mongodb.client.model.Filters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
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
