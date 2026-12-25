package io.elasticore.springboot3.http;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIncludeProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.elasticore.runtime.port.ExternalService;
import io.elasticore.runtime.port.HttpEndpoint;
import io.elasticore.springboot3.bean.ApplicationContextProvider;
import io.elasticore.springboot3.mask.Mask;
import io.elasticore.springboot3.mask.MaskType;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What the runtime proxy sends for an object in a multipart/form-data body without @contentType: a part for each field a
 * form of the same object has, under the name of the Java field, files as they are and an object inside as its JSON.
 */
public class PortMultipartBodyTest {

    /** Another entity a value object refers to, with every mark: its key and its plain fields are what is said of it. */
    public static class Clerk {
        private Long clerkId = 1L;
        private String name = "Kim";
        private String shift = "of the entity alone";

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        private String password = "its hash";

        @JsonIgnore
        private String note = "left out";

        @Mask(MaskType.PHONE)
        private String phone = "010-1234-5678";

        public String getPassword() {
            return password;
        }

        public String getNote() {
            return note;
        }

        public String getPhone() {
            return phone;
        }

        public Long getClerkId() {
            return clerkId;
        }

        public String getName() {
            return name;
        }

        public String getShift() {
            return shift;
        }
    }

    public static class Address {
        private String city = "Seoul";

        @JsonProperty("post_code")
        private String postCode = "04524";

        @JsonIgnore
        private String memo = "not in the JSON";

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        private String door = "1204";

        public String getCity() {
            return city;
        }

        public String getPostCode() {
            return postCode;
        }

        public String getMemo() {
            return memo;
        }

        public String getDoor() {
            return door;
        }
    }

    public enum Grade {
        GOLD
    }

    public static class Numbered {
        private String number = "A-1";

        public String getNumber() {
            return number;
        }
    }

    public static class Parcel extends Numbered {
        private static final String KIND = "parcel";

        private String title = "제목";
        private String none;
        private Long count = 12L;
        private Boolean fragile = true;
        private BigDecimal price = new BigDecimal("1200.00");
        private Grade grade = Grade.GOLD;
        private List<String> tags = Arrays.asList("a", null, "b");
        private byte[] label = {'L', 'B'};

        @JsonFormat(pattern = "yyyyMMdd")
        private LocalDate sentOn = LocalDate.of(2026, 12, 25);

        @JsonProperty("other_name")
        private String renamed = "r";

        /** A getter Jackson reads as the property aname, and one it reads as urgent. */
        private String aName = "of the field aName";

        private boolean isUrgent = true;

        @JsonIgnore
        private String note = "left out";

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        private String token = "sent, as in a form";

        @JsonIncludeProperties({"clerkId", "name"})
        private Clerk clerk = new Clerk();

        private Address address = new Address();
        private List<Address> stops = Arrays.asList(new Address(), new Address());

        public String getTitle() {
            return title;
        }

        public String getNone() {
            return none;
        }

        public Long getCount() {
            return count;
        }

        public Boolean getFragile() {
            return fragile;
        }

        public BigDecimal getPrice() {
            return price;
        }

        public Grade getGrade() {
            return grade;
        }

        public List<String> getTags() {
            return tags;
        }

        public byte[] getLabel() {
            return label;
        }

        public LocalDate getSentOn() {
            return sentOn;
        }

        public String getRenamed() {
            return renamed;
        }

        public String getAName() {
            return aName;
        }

        public boolean isUrgent() {
            return isUrgent;
        }

        public String getNote() {
            return note;
        }

        public String getToken() {
            return token;
        }

        public Clerk getClerk() {
            return clerk;
        }

        public Address getAddress() {
            return address;
        }

        public List<Address> getStops() {
            return stops;
        }

        /** Computed: no field, and so no part. */
        public String getSummary() {
            return KIND;
        }
    }

    public static class Upload {
        private String title = "t";
        private Resource file = file("one.txt", "ONE");
        private List<Resource> pages = Arrays.asList(file("1.txt", "P1"), file("2.txt", "P2"));
        private MultipartFile scan = new MockMultipartFile("scan", "scan.pdf", "application/pdf", new byte[] {'P'});
        private InputStream raw = new ByteArrayInputStream(new byte[] {'R'});

        @JsonIgnore
        private Resource draft = file("draft.txt", "DRAFT");

        public String getTitle() {
            return title;
        }

        public Resource getFile() {
            return file;
        }

        public List<Resource> getPages() {
            return pages;
        }

        public MultipartFile getScan() {
            return scan;
        }

        public InputStream getRaw() {
            return raw;
        }

        public Resource getDraft() {
            return draft;
        }
    }

    @ExternalService(protocol = "http", id = "shop.ParcelPort", url = "http://localhost:1")
    public interface ParcelPort {
        @HttpEndpoint(url = "/parcel", method = "POST", contentType = "multipart/form-data", paramNames = "body")
        String send(Parcel body);

        @HttpEndpoint(url = "/any", method = "POST", contentType = "multipart/form-data", paramNames = "body")
        String sendAny(Object body);

        @HttpEndpoint(
                url = "/upload",
                method = "POST",
                contentType = "Multipart/Form-Data",
                paramNames = "description,file")
        String upload(String description, Resource file);

        @HttpEndpoint(url = "/files", method = "POST", contentType = "multipart/form-data", paramNames = "files")
        String uploadAll(List<Resource> files);

        @HttpEndpoint(
                url = "/form",
                method = "POST",
                contentType = "application/x-www-form-urlencoded",
                paramNames = "body")
        String form(Holder body);
    }

    /** A value object with a part of its own that no answer shows, and a reference to an entity. */
    public static class Place {
        private Address address = new Address();

        @JsonIncludeProperties({"clerkId", "name"})
        private Clerk clerk = new Clerk();

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        private String gate = "G1";

        @JsonIgnore
        private String memo = "left out";

        @JsonIncludeProperties({"clerkId", "name"})
        private List<Clerk> helpers = Collections.singletonList(new Clerk());

        public Address getAddress() {
            return address;
        }

        public String getGate() {
            return gate;
        }

        public String getMemo() {
            return memo;
        }

        public Clerk getClerk() {
            return clerk;
        }

        public List<Clerk> getHelpers() {
            return helpers;
        }
    }

    public static class Holder {
        private Place place = new Place();

        public Place getPlace() {
            return place;
        }
    }

    private static Resource file(String name, String content) {
        return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return name;
            }
        };
    }

    private MockWebServer server;
    private ParcelPort port;

    @BeforeEach
    void start() throws IOException {
        server = new MockWebServer();
        server.start();
        new ApplicationContextProvider().setApplicationContext(new StaticApplicationContext());
        port = HttpServiceProxyFactory.createService(
                ParcelPort.class,
                ParcelPort.class.getAnnotation(ExternalService.class),
                new DefaultListableBeanFactory(),
                new MockEnvironment()
                        .withProperty("shop.ParcelPort.url", server.url("/").toString()));
        server.enqueue(
                new MockResponse().setHeader("Content-Type", "application/json").setBody("\"ok\""));
    }

    @AfterEach
    void stop() throws IOException {
        server.shutdown();
    }

    private static final Pattern BOUNDARY = Pattern.compile("boundary=\"?([^\";]+)");
    private static final Pattern NAME = Pattern.compile("; name=\"([^\"]*)\"(?:; filename=\"([^\"]*)\")?");

    /** The parts the server received: "name = content", with the file's name and a JSON part's type where it has one. */
    private List<String> received() throws InterruptedException {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        Matcher boundary = BOUNDARY.matcher(String.valueOf(request.getHeader("Content-Type")));
        assertThat(boundary.find()).as("a multipart body").isTrue();
        List<String> parts = new ArrayList<>();
        for (String part : request.getBody().readUtf8().split("--" + Pattern.quote(boundary.group(1)))) {
            int content = part.indexOf("\r\n\r\n");
            if (content < 0) {
                continue;
            }
            Matcher name = NAME.matcher(part.substring(0, content));
            assertThat(name.find()).as(part).isTrue();
            parts.add(name.group(1)
                    + (name.group(2) == null ? "" : " (" + name.group(2) + ")")
                    + (part.substring(0, content).contains("application/json") ? " as JSON" : "")
                    + " = "
                    + part.substring(content + 4, part.length() - 2));
        }
        return parts;
    }

    @Test
    public void thePartsAreTheFieldsOfAFormUnderTheirJavaNames() throws Exception {
        port.send(new Parcel());
        assertThat(received())
                .containsExactlyInAnyOrder(
                        "number = A-1",
                        "title = 제목",
                        "count = 12",
                        "fragile = true",
                        "price = 1200.00",
                        "grade = GOLD",
                        "tags = a",
                        "tags = b",
                        "label = LB",
                        "sentOn = 20261225",
                        "renamed = r",
                        "aName = of the field aName",
                        "isUrgent = true",
                        "token = sent, as in a form",
                        "clerk as JSON = {\"clerkId\":1,\"name\":\"Kim\"}",
                        "address as JSON = " + ADDRESS,
                        "stops as JSON = " + ADDRESS,
                        "stops as JSON = " + ADDRESS);
    }

    /** The @writeonly field of an object inside is sent as the body's own is: the whole of it is the request. */
    private static final String ADDRESS = "{\"city\":\"Seoul\",\"door\":\"1204\",\"post_code\":\"04524\"}";

    @Test
    public void aFileInTheBodyIsSentAsItIs() throws Exception {
        port.sendAny(new Upload());
        assertThat(received())
                .containsExactlyInAnyOrder(
                        "title = t",
                        "file (one.txt) = ONE",
                        "pages (1.txt) = P1",
                        "pages (2.txt) = P2",
                        "scan (scan.pdf) = P",
                        "raw = R");
    }

    /** The port guide's first example: the parameter is the part. */
    @Test
    public void aFileThatIsTheParameterIsAPartByItsName() throws Exception {
        port.upload("a description", file("one.txt", "ONE"));
        assertThat(received()).containsExactly("file (one.txt) = ONE");
    }

    @Test
    public void aListOfFilesIsAPartForEach() throws Exception {
        port.uploadAll(Arrays.asList(file("1.txt", "P1"), file("2.txt", "P2")));
        assertThat(received()).containsExactly("files (1.txt) = P1", "files (2.txt) = P2");
    }

    @Test
    public void theKeysOfAMapAreItsParts() throws Exception {
        Map<String, Object> body = Collections.singletonMap("address", new Address());
        port.sendAny(body);
        assertThat(received()).containsExactly("address as JSON = " + ADDRESS);
    }

    @Test
    public void aValueWithoutNamedFieldsIsRefused() {
        assertThatThrownBy(() -> HttpCodecs.PLAIN.addParts(null, file("one.txt", "ONE")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Put it in a DTO");
    }

    /**
     * A request is its own objects, whole, at every depth: what no answer shows of them is sent. An entity one of them
     * refers to is none of them, and goes as its key and plain fields, whatever marks its others have.
     */
    @Test
    public void theObjectsOfARequestAreSentWholeAndAReferredEntityIsNot() throws Exception {
        String clerk = "{\"clerkId\":1,\"name\":\"Kim\"}";
        String place =
                "{\"address\":" + ADDRESS + ",\"clerk\":" + clerk + ",\"gate\":\"G1\",\"helpers\":[" + clerk + "]}";
        port.sendAny(new Holder());
        assertThat(received()).containsExactly("place as JSON = " + place);

        server.enqueue(
                new MockResponse().setHeader("Content-Type", "application/json").setBody("\"ok\""));
        port.form(new Holder());
        assertThat(java.net.URLDecoder.decode(
                        server.takeRequest(5, TimeUnit.SECONDS).getBody().readUtf8(), StandardCharsets.UTF_8))
                .isEqualTo("place=" + place);
    }
}
