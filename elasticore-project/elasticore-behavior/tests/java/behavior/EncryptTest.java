package behavior;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** A patient's columns, kept by the application's own ciphers: what the store holds, what the API says and finds. */
class EncryptTest extends Behavior {

    @BeforeEach
    void capability() {
        encryptedColumnsAreKept();
    }

    private long patient(String name, String phone) {
        return post(VISITOR, "/shop/patient", of("name", name, "phone", phone, "memo", "a note")).is(200).id("patientId");
    }

    private Map<String, Object> row(long id) {
        return stored.row("patient", "patientId", id);
    }

    private int found(String field, Object value) {
        return post(VISITOR, "/shop/patient/search", of(field, value)).is(200).at("content").size();
    }

    @Test
    @DisplayName("each column is written by the cipher its policy names, and read as the value")
    void theCipherOfThePolicy() {
        long id = patient("Kim", "010-1234-5678");

        Map<String, Object> row = row(id);
        assertThat((String) row.get("name")).startsWith("nameCipher:").doesNotContain("Kim");
        assertThat((String) row.get("phone")).startsWith("phone-cipher:").doesNotContain("1234");
        assertThat((String) row.get("memo")).startsWith("companyCipher:").doesNotContain("note");

        Answer read = get(VISITOR, "/shop/patient/" + id).is(200);
        assertThat(read.at("name").asText()).isEqualTo("Kim");
        assertThat(read.at("phone").asText()).isEqualTo("010-1234-5678");
        assertThat(read.at("memo").asText()).isEqualTo("a note");
    }

    @Test
    @DisplayName("a value object's column too, in each place the value is embedded")
    void theCipherOfAValueObjectsPolicy() {
        Answer created = post(VISITOR, "/shop/patient", of("name", "Lee", "father", of("kinName", "Lee", "kinPhone", "02-111-2222"),
                "mother", of("kinName", "Choi", "kinPhone", "02-333-4444"))).is(200);
        if (!created.body().has("father")) return; // layered JPA: the DTO does not carry the value object (env guide)
        long id = created.id("patientId");

        Map<String, Object> row = row(id);
        assertThat((String) row.get("kinPhone")).startsWith("phone-cipher:").doesNotContain("2222");
        assertThat((String) row.get("motherKinPhone")).startsWith("phone-cipher:").doesNotContain("4444");
        assertThat(row.get("motherKinName")).isEqualTo("Choi");

        Answer read = get(VISITOR, "/shop/patient/" + id).is(200);
        assertThat(read.at("father").path("kinPhone").asText()).as(read.text()).isEqualTo("02-111-2222");
        assertThat(read.at("mother").path("kinPhone").asText()).as(read.text()).isEqualTo("02-333-4444");
    }

    @Test
    @DisplayName("a searched encrypted column of an @abstract parent is found in whoever extends it, beside one of its own too")
    void theIndexOfAParentsColumn() {
        String mobile = "010" + System.nanoTime() % 1_000_000_000;
        String pager = "p" + System.nanoTime();
        long donor = post(VISITOR, "/shop/donor", of("mobile", mobile)).is(200).id("donorId");
        long nurse = post(VISITOR, "/shop/nurse", of("mobile", mobile, "pager", pager)).is(200).id("nurseId");

        assertThat((String) stored.row("donor", "donorId", donor).get("mobile")).startsWith("phone-cipher:").doesNotContain(mobile);
        assertThat((String) stored.row("nurse", "nurseId", nurse).get("pager")).startsWith("companyCipher:").doesNotContain(pager);
        assertThat(post(VISITOR, "/shop/donor/search", of("mobile", mobile)).is(200).at("content")).hasSize(1);
        assertThat(post(VISITOR, "/shop/nurse/search", of("mobile", mobile, "pager", pager)).is(200).at("content")).hasSize(1);
        assertThat(post(VISITOR, "/shop/nurse/search", of("mobile", mobile, "pager", pager + "x")).is(200).at("content")).isEmpty();
    }

    @Test
    @DisplayName("a member's encrypted column is encrypted, and read as the value with its root")
    void aMembersColumn() {
        membersAreWritten();
        String no = "g" + System.nanoTime() % 1_000_000_000;
        long donor = post(VISITOR, "/shop/donor", of("gifts", list(of("giftNo", no, "receipt", "R-1")))).is(200).id("donorId");

        Map<String, Object> gift = stored.memberOf("donor", donor, "gifts", "gift", "giftNo", no);
        assertThat((String) gift.get("receipt")).startsWith("companyCipher:").doesNotContain("R-1");
        assertThat(get(VISITOR, "/shop/donor/" + donor).is(200).at("gifts").get(0).path("receipt").asText()).isEqualTo("R-1");
    }

    @Test
    @DisplayName("the blind index is the runtime's, whatever cipher keeps the column: found by an equal value, after an update too")
    void foundByItsIndex() {
        String name = "N" + System.nanoTime();
        long id = patient(name, "010-1234-5678");
        assertThat(found("name", name)).isEqualTo(1);
        assertThat(found("name", name + "x")).isZero();

        put(VISITOR, "/shop/patient", sentBack(get(VISITOR, "/shop/patient/" + id).is(200), "name", name + "x")).is(200);

        assertThat(found("name", name)).isZero();
        assertThat(found("name", name + "x")).isEqualTo(1);
        assertThat((String) row(id).get("name")).startsWith("nameCipher:");
    }
}
