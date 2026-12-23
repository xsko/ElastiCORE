package behavior;

import io.elasticore.springboot3.security.CurrentUser;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** The generated domains as an application. Who asks is what the test's request says ({@link Caller}). */
@SpringBootApplication
public class BehaviorApp {

    static final String USER = "X-Test-User";
    static final String ROLE = "X-Test-Role";

    @Bean
    CurrentUser testUser() {
        return new CurrentUser() {
            @Override
            public boolean system() {
                return CurrentUser.inSystemScope();
            }

            @Override
            public Object id() {
                String id = header(USER);
                return id == null ? null : Long.valueOf(id);
            }

            @Override
            public boolean hasRole(String role) {
                return role.equals(header(ROLE));
            }
        };
    }

    private static String header(String name) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        return request instanceof ServletRequestAttributes ? ((ServletRequestAttributes) request).getRequest().getHeader(name) : null;
    }
}
