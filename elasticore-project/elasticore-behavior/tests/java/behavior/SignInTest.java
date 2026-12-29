package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The generated sign-in: a login is one person's alone. */
class SignInTest extends Behavior {

    /** A DTO on Spring Boot 3 calls the field pword; the body of a sign-in has the name the generated client sends. */
    private Answer signUp(String login, String secret) {
        return post(VISITOR, "/account/signer", of("name", "Lee", "login", login, "pWord", secret, "pword", secret));
    }

    private Answer signIn(String login, String secret) {
        return post(VISITOR, "/account/signer/signin", of("login", login, "pWord", secret));
    }

    @Test
    @DisplayName("a login that is taken is refused, and its owner signs in as before")
    void aLoginIsTakenOnce() {
        String login = "lee" + System.nanoTime();
        long id = signUp(login, "first").is(200).id("signerId");
        signIn(login, "first").is(200);

        // Looked for before the row is written: a table from before it had the unique index answers the same.
        assertThat(signUp(login, "second").is(409).text()).contains("with this login exists already");

        assertThat(signIn(login, "first").is(200).at("signerId").asLong()).isEqualTo(id);
        signIn(login, "second").is(401);
    }

    @Test
    @DisplayName("nor does an update take another one's login")
    void anUpdateTakesNoOthersLogin() {
        String login = "kim" + System.nanoTime();
        signUp(login, "first").is(200);
        long other = signUp(login + "b", "other").is(200).id("signerId");

        put(user(other), "/account/signer", of("signerId", other, "name", "Lee", "login", login))
                .is(409);

        signIn(login, "first").is(200);
        signIn(login + "b", "other").is(200);
    }
}
