package io.elasticore.springboot.autoconfigure;

import io.elasticore.springboot3.crypto.BlindIndexListener;
import java.util.Collection;
import org.apache.ibatis.mapping.ResultMap;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.util.ClassUtils;

/**
 * Whether a class MyBatis maps keeps a blind index - its generated entity has {@code indexEncrypted()}. JPA says so
 * by making the listener that calls it; a MyBatis service calls it itself, so the start asks the mappings.
 */
final class MyBatisIndexes {

    private MyBatisIndexes() {}

    static boolean any(ListableBeanFactory beans) {
        for (SqlSessionFactory factory :
                beans.getBeansOfType(SqlSessionFactory.class, false, false).values()) {
            // Two maps of one short name leave a marker among them that is no ResultMap.
            Collection<?> maps = factory.getConfiguration().getResultMaps();
            for (Object map : maps) {
                if (map instanceof ResultMap mapped
                        && ClassUtils.hasMethod(mapped.getType(), BlindIndexListener.METHOD)) return true;
            }
        }
        return false;
    }
}
