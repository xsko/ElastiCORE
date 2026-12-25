package io.elasticore.springboot3.http;

import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * What the parts of a multipart body are beside the JSON of its object: which values are files, sent as they are, and
 * the name of a part. HttpCodecs, of which there is one for each Jackson, takes the object apart.
 */
final class MultipartParts {

    /** The values that are sent as they are, not as their JSON. */
    static final List<Class<?>> FILES =
            List.of(Resource.class, MultipartFile.class, InputStream.class, HttpEntity.class);

    private MultipartParts() {}

    static boolean isFile(Object value) {
        for (Class<?> file : FILES) {
            if (file.isInstance(value)) {
                return true;
            }
        }
        return false;
    }

    /** A file as Spring sends one: an uploaded file and an open stream as the Resource of them. */
    static Object file(Object value) {
        if (value instanceof MultipartFile) {
            return ((MultipartFile) value).getResource();
        }
        if (value instanceof InputStream) {
            return new InputStreamResource((InputStream) value);
        }
        return value;
    }

    /**
     * The body of a multipart request for one argument of a port: the object whose fields are the parts, or, for an
     * argument that is a file or a list itself, one part under the parameter's name.
     */
    static Object body(String parameter, Object argument) {
        return isFile(argument) || argument instanceof Collection
                ? Collections.singletonMap(parameter, argument)
                : argument;
    }

    /** An object inside the object: its JSON, a part with a type of its own, as @contentType(application/json) sends one. */
    static HttpEntity<String> json(String text) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("application", "json", StandardCharsets.UTF_8));
        return new HttpEntity<>(text, headers);
    }

    /**
     * The name of the Java field a getter reads, or null when it reads none: a part has always been named after the
     * field, also where the JSON has another name. A getter finds its field whatever its first letters are: Jackson
     * calls the property of getAName aname, and that of isNew new.
     */
    static String fieldRead(Class<?> type, String getter) {
        String bare =
                getter.startsWith("get") ? getter.substring(3) : getter.startsWith("is") ? getter.substring(2) : getter;
        String found = null;
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                if (field.getName().equals(getter)) {
                    return getter;
                }
                if (found == null && field.getName().equalsIgnoreCase(bare)) {
                    found = field.getName();
                }
            }
        }
        return found;
    }
}
