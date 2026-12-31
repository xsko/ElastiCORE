# ElastiCORE 마이그레이션 가이드: 2.x → 3.0, 그리고 3.0 → 3.1

3.0 이 생성한 프로젝트를 3.1 로 올린다면 바로 아래 "3.0 → 3.1" 에서 시작합니다. 2.x 프로젝트는 그 뒤의 "요약: 고칠 것이
없습니다" 에서 시작합니다: 거기서부터는 전부 2.x → 3.0 이야기입니다.

## 3.0 → 3.1

3.1 은 `3.1.0`, `3.1.1`, ... 로 번호를 붙입니다(3.0 은 `3.0.YYMMDD` 그대로). 3.0 프로젝트를 3.1 로 올리면 아래 자리들에서
생성되는 것이 바뀝니다. 각 항목은 누구에게 해당하는지, 무엇이 보이는지, 무엇을 할지, 그리고 설정이나 DSL 표기로 3.0 의
동작을 유지할 수 있으면 그 방법을 적습니다. 빌드나 클라이언트를 깨뜨릴 가능성이 큰 것부터 차례로 놓았습니다.

### 체크리스트 (Checklist)

1. **버전.** 플러그인과 모든 ElastiCORE 라이브러리를 같은 3.1 버전으로 올립니다: `id 'io.elasticore' version '3.1.0'`,
   `io.elasticore:elasticore-base`, 그리고 `elasticore-springboot3` 또는 `elasticore-springboot4`. 생성 코드는 같은 버전의
   런타임 클래스를 부르므로, 옛 런타임으로는 컴파일되지 않습니다.
2. **점검.** `./gradlew elcoreMigrationCheck` 는 다음 빌드를 아무것도 쓰지 않고 돌려
   `build/elasticore/migration-check.md` 를 씁니다. 3.0 이 생성한 프로젝트라면 그 안의 "Changes 3.1 makes in this project"
   절이 아래 항목들이 이 프로젝트에서 찾은 것을 항목 제목(영문)과 함께 나열하고, 그 뒤의 절들은 2.x 때처럼 충돌, 개발자의
   것으로 남는 파일, 지워지는 파일을 나열합니다. 점검은 DDL 단계를 돌리지 않고 `orm.xml`(`mapping: xml`)도 쓰지
   않습니다. 그 단계가 쓰는 파일(`db/schema-<db>.sql`, `META-INF/orm.xml`)은 지워지는 파일이 아니라 "Not checked"
   절에 나옵니다. 항목은 모델에서 나오므로, 이미 3.1 로 빌드한 프로젝트에도 다시
   나옵니다. 한 번 처리했으면 더 할 것은 없습니다. 점검은 Java 프로젝트를 읽습니다. Kotlin 프로젝트는
   `./gradlew elcoreValidate` 가 빌드가 바꿀 파일을 나열합니다.
3. **빌드.** `./gradlew build`. 컴파일되지 않는 것(처음 두 항목)을 고치고, `CONFLICT` 를 하나씩 풀고, `KEPT` 줄이 가리키는 것을
   손으로 옮깁니다. "DSL no longer read since 3.1" 아래의 알림은 빌드를 실패시키지 않습니다.
4. **테스트.** 테스트를 돌리고 클라이언트에서 API 를 불러 봅니다. 소스를 `.elasticore/generated-base.zip` 과 함께 커밋합니다.

### html 필드: clean·plain 메서드 (html fields: the clean and plain methods)

**누구:** `html` 필드가 있는 엔티티(#217). **보이는 것:** CoreService 에 필드마다 `@safe`·`@plain` 이 말하는 일을 하는 한 쌍이
생깁니다 - `protected String cleanContent(Post row, String html)` 와, `@plain` 이 사본을 가리키면
`plainContent` (Kotlin: `protected open fun cleanContent(row: Post, html: String?): String?`). 서비스는 요청(또는 명령)이 행을
바꾼 뒤, 그 필드가 바뀐 경우에만 정리합니다: 바뀌지 않은 필드는 다시 정리하지 않습니다.
엔티티의 `cleanHtml()` 은 그것을 부르는 개발자 코드를 위해 남습니다.
**할 일:** `XxxService`(`XxxCoreService` 를 상속)에 같은 이름의 메서드가 이미 있을 수 있습니다:
- 매개변수는 같고(`Post`, `String`) 반환 타입이 다르거나, 접근이 더 좁거나(package-private, `private`), `static` 이거나
  검사 예외를 `throws` 하면: 컴파일되지 않습니다 - 이름을 바꾸세요(Kotlin 에서는 `html: String` 도 `String?` 처럼 부딪힙니다);
- 매개변수가 같고 `protected` 또는 `public` 이며 `String` 을 반환하면: 오버라이드가 되어 이제 정리를 맡습니다 - 그 용도일
  때만 두세요. Kotlin 에서는 `override` 가 있어야 하고, 없으면 컴파일되지 않습니다;
- 매개변수가 다르면: 오버로드라 컴파일됩니다. 정리처럼 읽히면 이름을 바꾸세요.
필드가 `html` 이 되기 전에 저장된 값은 바뀌기 전까지 다시 정리하지 않습니다. 마크업을 원하는 대로 다루려면 이 쌍을
오버라이드합니다(애너테이션 가이드 "html / @safe / @plain"). **3.0 의 동작:** 설정은 없습니다. 이 쌍이 3.0 이 하던 일을 하고,
바뀌지 않은 필드를 다시 정리하지 않는 것에도 설정은 없습니다.

### CoreService: searchCondition·shown (CoreService: searchCondition and shown)

**누구:** 서비스가 있는 모든 엔티티(#394, #178). **보이는 것:** CoreService 에 `searchCondition`, `shown`, `shownInList` 가
생깁니다. `XxxService` 가 override 할 자리입니다(`elasticore-dev-guide.md` 의 "모든 검색에 조건을 더하기", "행마다 무엇을
보일지"). override 하기 전에는 아무 일도 하지 않습니다: 같은 행이 나오고 같은 응답이 갑니다. MyBatis 에서는 매퍼와 그 XML 이,
MyBatis 나 MongoDB 를 쓰는 ddd·hexagonal 에서는 쿼리 포트와 어댑터가 함께 바뀝니다.
**할 일:** `XxxService` 에 이 이름의 메서드가 이미 있을 수 있습니다:
- 매개변수가 같으면: 이제부터 CoreService 가 그것을 부릅니다. dev 가이드가 그 이름에 대해 말하는 일을 한다면 두고, 아니면
  이름을 바꾸세요. Java 에서 `private` 이거나 `static` 이거나 반환 타입이 다르면 컴파일되지 않고, Kotlin 에서는 `override` 가 필요합니다;
- 매개변수가 다르면: 오버로드라 컴파일됩니다.
매퍼의 `findBySearch`·`countBySearch` 나, 검색 DTO 로 쿼리 포트의 `findAll`·`count` 를 부르는 코드는 전처럼 컴파일됩니다. 다만
Java 코드가 Kotlin 매퍼를 부르면 조건도 넘겨야 합니다(없으면 `null`). 그런 포트를 직접 구현한 클래스는 새 메서드를 써야 하고,
옛 메서드에 건 Mockito 스텁은 더 이상 서비스가 부르는 것이 아닙니다.
**3.0 의 동작:** 하나도 override 하지 않으면 됩니다.

### gRPC 클라이언트: 다시 DTO 클래스 (gRPC client: the DTO classes again)

**누구:** `@client` 가 붙은 proto 포트(Java·Kotlin)에, `params:` 나 `return:` 이 보통의 `dto:` 타입인 rpc 나 `params:` 가
없는 rpc 가 있는 경우(#485). **보이는 것:** 생성되는 `<Service>Client` 가 2.x 의 것과 같은 타입을 받고 돌려줍니다. 보통의
`dto:` 타입은 DTO 클래스이고, protobuf 메시지와는 `Mapper` 로 서로 옮깁니다:
`public com.acme.dto.PlaceOrderResp placeOrder(com.acme.dto.PlaceOrderReq input)`. 3.0 은 메시지로
`public PlaceOrderResp placeOrder(PlaceOrderReq request)` 라고 썼습니다. `params:` 가 없는 rpc 는 파라미터를 받지 않습니다
(3.0: `_Empty request`). `@proto`(또는 `@grpc`)로 표시한 DTO 는 3.0 처럼 메시지입니다. Java 클라이언트는 다시 2.x 의 것과
한 줄 한 줄 같고("작은 변경"의 데드라인이 더해집니다), 서버 스텁(`...Provider`)과 `.proto` 는 바뀌지 않습니다.
**할 일:** 클라이언트를 메시지로 부르는 개발자 코드는 컴파일되지 않습니다: DTO 를 넘기고 돌려받은 DTO 를 읽고,
`params:` 가 없는 rpc 의 인자는 지웁니다. `Mapper` 는 열거형을 상수 이름으로 옮기고 중첩 DTO 와 그 목록도 옮기지만,
`bytes` 와 다시 읽는 날짜나 소수는 비워 두고 표준 오류에 경고만 찍습니다: 그런 DTO 는 `@proto` 로 표시해 protobuf
메시지를 그대로 주고받게 합니다(포트 가이드 "4. gRPC Port"). 3.0 에서 개발자의 파일로 둔 2.x 클라이언트(generate-once
표식)는 그대로 남습니다. 표식을 지우면 빌드가 같은 모양으로 다시 관리합니다.
**3.0 의 동작:** 개발자 코드가 메시지를 계속 쓸 타입은 그 DTO 를 `@proto` 로 표시합니다(`meta: dto @proto`).
그러면 클라이언트가 그 메시지를 받거나 돌려줍니다.

### JPA 의 @OneToOne(mappedBy): 반대편 컬럼 (@OneToOne(mappedBy) under JPA: the inverse column)

**누구:** JPA 코드(Java·Kotlin, 모든 아키텍처)에
`customer: Customer @OneToOne(mappedBy="vipProfile")` 같은 줄이 있는 경우(#407). **보이는 것:** 그쪽은 반대편입니다 -
자기 컬럼 없이 `@OneToOne(mappedBy = "vipProfile")`. 프로젝트 DDL(`db/schema-*.sql`)에서 반대편 테이블의
컬럼(`shop_vip_profile.customer_customer_id`), 그 외래 키, 그 유니크 인덱스가 빠지고, 매퍼는 그쪽의 DTO 키를 더 쓰지
않습니다(`VipProfileDTO.customerCustomerId` 는 읽기만 합니다). 관계는 소유 쪽의
컬럼(`shop_customer.vip_profile_profile_id`)입니다. 3.0 에는 컬럼이 둘 있었고, JPA 는 그것을 별개의 관계 둘로 매핑했습니다.
**할 일:** 반대편 컬럼만 채워진 곳(`VipProfile.customer` 나 그 DTO 키로 이은 쌍)은 그 컬럼을 지우기 전에 소유 쪽으로
복사합니다. 생성된 Flyway 마이그레이션은 스스로 지우지 않습니다: 검토할 변경 사이에
`DROP COLUMN` 을 주석으로 나열합니다.

```sql
-- H2, PostgreSQL, Oracle
UPDATE shop_customer c SET vip_profile_profile_id = (SELECT v.profile_id FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id) WHERE c.vip_profile_profile_id IS NULL AND EXISTS (SELECT 1 FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id);
-- SQL Server
UPDATE c SET vip_profile_profile_id = v.profile_id FROM shop_customer c JOIN shop_vip_profile v ON v.customer_customer_id = c.customer_id WHERE c.vip_profile_profile_id IS NULL;
```

그다음 그 컬럼의 외래 키, 유니크 인덱스, 컬럼을 지웁니다. `NOT NULL` 로 만든 컬럼(필드가 필수 `!` 였던 경우)은 지우거나
NULL 을 허용하기 전까지 새 행을 모두 거절합니다. 반대편 DTO 키로 쌍을 잇던 클라이언트는 대신
소유 쪽 키를 보냅니다. **3.0 의 동작:** 3.0 코드에는 없습니다(2.x 호환 출력 `output = 'v2'` 는
컬럼 둘을 유지합니다). 되돌아오는 to-one 필드를 가리키지 않는 `mappedBy` 는 DSL 경고이고, 그 필드는 자기 컬럼을 유지합니다.

### 값 객체: 물려받은 필드와 접두어 컬럼 (Value objects: inherited fields and prefixed columns)

**누구:** 다른 값 객체나 `@abstract` 클래스를 상속한 값 객체(`@embeddable`), `@embedded(접두어)` 아래에 다른 값 객체를 담은 값 객체, 그리고
Hibernate 가 테이블을 만드는(`ddl-auto`) JPA 프로젝트의 `@embedded(접두어)`. **보이는 것:**
- *물려받은 필드가 저장됩니다.* 3.0 은 MyBatis 에서는 전부, JPA 에서는 값 객체에서 물려받은 것을 저장하지 않았습니다: 컬럼이 없고 응답은 늘
  `null` 이었습니다. 이제 담는 곳마다 컬럼이 생깁니다(`hall_fee`). 다음 마이그레이션이 빈 컬럼을 추가하며, 전에 보낸 값은 남아 있지 않습니다.
- *상속된 값 객체는 `@MappedSuperclass` 입니다.* Hibernate 6.6 (Spring Boot 3.4) 부터는 부모를 한 번 담은 엔티티(`spot: Spot @Embedded`)에 자식의
  컬럼과 `spot_dtype NOT NULL` 이 생겼습니다. 이제 아무도 채우지 않으므로 배포 전에 지우세요. 그대로 두면 insert 가 모두 실패합니다.
  Hibernate 가 만든 테이블에만 있고, 프로젝트 DDL 에는 없던 컬럼입니다.
- *접두어가 붙는 이름.* `@abstract` 클래스에서 온 필드와 안쪽 값 객체의 필드는 바깥 접두어 없이 저장되었습니다. 이제 붙습니다:
  `memo` 는 `home_memo`, `lat` 은 `home_lat`. `ddl-auto: update` 는 새 컬럼을 만들고 옛 컬럼을 값과 함께 남겨 둡니다.
- *오버라이드가 컬럼 전체를 말합니다.* `@AttributeOverride(name = "fee", column = @Column(name = "hall_fee", precision = 10, scale = 3))`. 3.0 은
  이름만 적어서 Hibernate 가 `decimal(12.5)` 를 반올림되는 `numeric(38,2)` 로, `string(500)` 과 `text` 를 255자로 만들었습니다.
  프로젝트 DDL 과 직접 만든 스키마는 원래 맞았고, 거기서는 클래스의 글자만 바뀝니다.
- *값 객체 안의 값 객체*가 layered JPA 의 응답에 실리고 생성 요청으로도 저장됩니다: 3.0 은 수정 요청으로만 저장했습니다. 그리고
  `@updatable(false)` 인 필드는 MyBatis 에서도, 접두어가 붙어도 처음 값을 지킵니다.
- *ddd·hexagonal Java 의 `@dto` 값 객체*가 컴파일됩니다: 매퍼가 생성자로 만듭니다. 엔티티까지 참조하는 값 객체라면
  빌드가 멈춥니다: 참조를 값을 담은 엔티티에 두거나, 값 객체에서 `@dto` 를 빼세요(MyBatis 에서는 이 방법이 안 됩니다).
- *값 객체가 `@abstract` 클래스에서 물려받은 참조, 컬렉션, 다른 값 객체, `java.time.Period`*(`createdBy: User @ManyToOne`)는 전과 같이 MyBatis 에서 컬럼이 없습니다.
  빌드는 계속되고 DSL 경고로 알려 줍니다. 값 객체가 직접 선언한 것이라면 빌드가 멈춥니다. 값을 담은 엔티티에 두세요.
- *접두어 아래 값 객체 안의 관계*(JPA)는 접두어가 붙은 컬럼 `home_clerk` 로 읽습니다. 프로젝트 DDL 에는 처음부터 이 이름이었는데 3.0 은
  `clerk_clerk_id` 를 읽어서, 그 DDL 로는 애플리케이션이 시작되지 않았습니다. Hibernate 가 만든 테이블에서는 컬럼 이름이 바뀝니다.
- 선택으로 담은 값 위의 *`@abstract` 클래스의 `!` 필드*는 그 테이블에서 NULL 을 허용합니다: 3.0 은 값이 없는 행을 거절했습니다.
- *값 객체 필드의 `@unique`* 는 담는 자리마다, 목록이면 그 테이블에 유일 인덱스를 만듭니다. JPA 와 MyBatis 모두 같습니다(`uk_store_home_no`). 3.0 의 프로젝트 DDL
  에는 하나도 없었습니다. MongoDB 는 문서의 인덱스이고 `auto-index-creation` 을 켰다면 시작할 때 만들어집니다. 3.0 이 빠뜨린
  `@abstract` 클래스의 `@unique` 필드와 두 번째부터의 `@index` 도 함께 생깁니다. 이미 있는 값을 가진 두 번째 행에는 409 를 돌려줍니다.
- *값 객체의 `datetime`* 은 ddd, hexagonal, MyBatis, MongoDB 의 JSON 에서 행의 필드처럼 `2026-12-25 10:11:12` 입니다. 3.0 은 여기서
  `2026-12-25T10:11:12` 를 주고받았고, 이제 그 모양은 거절합니다(400). `date` 는 `@format` 을 따릅니다. 읽거나 보내는 클라이언트도 바꾸세요.
- *`@abstract` 클래스에서 온 필드의 검사*와 값 객체 안에 담은 값 객체의 검사가 같은 모드에서 이루어집니다: 필수 필드(`memo: string(30)!`)가
  없거나 너무 길면 400 입니다.
- *값 객체 안의 값 객체로 하는 정렬*은 그 부분을 적습니다: `box.pin.tel+`. 전체를 적은 `box.pin+` 은 400 으로 답합니다.
- *layered 의 DTO 가 따로 이름 붙인 부분*(`homeFee @ref(home.fee)`)은 행에 값 객체가 없어도 저장됩니다: 3.0 은 200 으로 답하고
  아무것도 저장하지 않았습니다.
- *수정 요청에서 빠진 필수 부분*은 새 값이거나 있던 값을 바꾸는 값이면 400 입니다(`home.spotNo: must not be null`): 3.0 은 그 부분이
  빈 채로 저장했습니다. ddd·hexagonal·MyBatis·MongoDB 에 값의 일부만 보내던 클라이언트는 필수 부분을 모두 보냅니다.
**할 일:** Hibernate 가 만든 테이블에서 `ddl-auto: update` 는 컬럼을 넓히지도, 이름을 바꾸지도 않습니다. 새 버전을 시작하기 전에 직접
바꾸세요(PostgreSQL 예). 이미 소수 둘째 자리로 반올림된 값은 되살릴 수 없습니다.

```sql
ALTER TABLE fair ALTER COLUMN hall_fee TYPE numeric(10,3);     -- 소수가 두 자리보다 많은 decimal 과 money
ALTER TABLE fair ALTER COLUMN hall_note TYPE varchar(500);     -- 255자보다 긴 string, 그리고 text
ALTER TABLE store RENAME COLUMN memo TO home_memo;             -- 접두어가 붙는 이름
ALTER TABLE store RENAME COLUMN clerk_clerk_id TO home_clerk;  -- 값 객체 안 관계의 키
ALTER TABLE store ALTER COLUMN code DROP NOT NULL;             -- 선택으로 담은 값 위 @abstract 클래스의 필수 필드
ALTER TABLE stop DROP COLUMN spot_dtype;                       -- 함께 있던 자식의 컬럼도
```

유일 인덱스를 추가하는 마이그레이션은 같은 값을 가진 행이 둘 이상이면 실패합니다. 새로 만드는 `uk_` 인덱스마다 먼저 확인하세요:
`SELECT home_no FROM store GROUP BY home_no HAVING COUNT(home_no) > 1`.

**3.0 의 동작:** 설정은 없습니다. `@unique` 를 지우거나 `@unique(false)` 로 적으면 인덱스가 없습니다. `output = 'v2'` 는 2.x 가 쓰는 대로 씁니다.

### @transient 필드 (@transient fields)

**누구:** JPA 나 MongoDB 에서 `@transient` 를 적은 필드. 이 단어는 어느 가이드에도 없었고 2.x 는 읽지 않습니다. **보이는 것:** 필드가 컬럼에도
문서에도 더는 없습니다. MyBatis 는 전부터 저장하지 않았습니다. 새 행의 값은 요청이 끝나면 사라지고, 다시 읽은 행에는 없습니다. 컬럼은 값과 함께
테이블에 남아 있고, 다음 마이그레이션이 지울 컬럼으로 알려 줍니다. `!` 필드의 컬럼은 NOT NULL 이라서, 지우거나 NULL 을 허용하기 전까지 새 행을
모두 거절합니다. **할 일:** 값을 계속 저장할 필드라면 빌드 전에 `@transient` 를 지우세요. 그러면 3.0 이 쓰던 코드 그대로입니다. 아니라면 컬럼을
지우세요. 이런 필드의 검색이나 `@unique` 는 이유를 알리며 빌드를 멈춥니다.
**3.0 의 동작:** 단어를 뺀 필드입니다.

### enum 필드의 @column (@column on an enumeration field)

**누구:** 타입이 enum 인 필드에 `@column`, `@col`, `@db` 를 적은 경우: `role: UserRole @column(ROLE_CD)`. JPA(Java·Kotlin,
모든 아키텍처)는 셋 다, MyBatis 는 `@db` 만 해당합니다(`@column` 과 `@col` 은 이미 읽었습니다). 값 목록
(`List<String>`)과 DSL 에 없는 타입의 필드, `@abstract` 부모의 필드, `@embeddable` 의 필드도
같습니다. **보이는 것:** 컬럼이 적은 이름대로 `role_cd` 가 됩니다. 3.0 은 2.x 처럼 이 이름을 알림 없이 빼고
`role` 에 저장했습니다. 엔티티나 `orm.xml`, 매퍼 XML, DDL, `schema.yml` 에 새 이름이 나오고, 옛 컬럼을 적은 `@Index` 는
새 컬럼을 가리킵니다. `@embedded(prefix)` 로 넣은 값은 그대로 `prefix_role` 입니다.
**할 일:** 새 코드를 실행하기 전에 컬럼 이름을 바꿉니다. `elcoreMigrationCheck` 가 하나씩 나열합니다. 마이그레이션이 이름을
바꿔 주지 않으면 컬럼이 바뀌는 그 빌드가 한 번 알립니다: `This build calls these columns otherwise`.

```sql
-- PostgreSQL, Oracle
ALTER TABLE member RENAME COLUMN role TO role_cd;
-- H2
ALTER TABLE member ALTER COLUMN role RENAME TO role_cd;
-- SQL Server
EXEC sp_rename 'member.role', 'role_cd', 'COLUMN';
```

이름이 한 enum 에서 다른 enum 으로 옮겨 가면 순서가 중요합니다. 틀리면 필드가 다른 필드의 값을 읽습니다: `rank @column(rank_cd)` 옆의
`role @column(rank)` 라면 `rank` 부터 바꾸고, 서로 자리를 바꾸는 둘은 다른 이름을 거칩니다. 목록에 먼저 바꿀 것이 나옵니다.
한 테이블을 쓰는 자식들(`@rollup`)은 컬럼을 함께 쓸 수 있습니다. 하나는 `kind` 를 그대로 두고 다른 하나가 `kind @column(kind_cd)` 가 되면,
`kind_cd` 를 추가하고 그 엔티티의 행만 값을 복사합니다: `UPDATE payment SET kind_cd = kind WHERE dtype IN ('CARD')`.

`ddl { migration = 'flyway' }` 를 쓰면 다음 빌드가 이 모두를 마이그레이션으로 한 번 쓰고, 값은 그대로 남습니다. 그 뒤의 컬럼 이름은 DSL 이 정합니다:
나중에 두 필드가 이름을 서로 바꾸면 컬럼은 그대로라서 아무것도 쓰지 않고, 각 필드가 상대의 값을 읽습니다. 다른 필드도 같습니다.
`ddl-auto: update` 면 Hibernate 가 `role` 옆에 빈 `role_cd` 를 추가해 모든 행이 역할 없는 행으로 읽힙니다. 먼저 이름을 바꾸세요.
`validate` 면 그 컬럼이 생길 때까지 애플리케이션이 시작되지 않습니다. 직접 쓴 SQL(네이티브 쿼리, `@formula`, 포트의 SQL,
뷰)도 `role_cd` 로 고칩니다. **3.0 의 동작:** 필드에서 그 표기를 빼거나, 지금 컬럼의 이름을 적습니다:
`@column(role)`.

### 키가 enum 인 엔티티 (A key that is an enumeration)

**누구:** JPA(Java·Kotlin, 모든 아키텍처)에서 키가 코드를 가진 enum 하나인 엔티티: `subject: Kind @id` 와
`Kind: enum @db(code)`, 그리고 그 테이블에 이미 행이 있는 경우. 3.0 과 2.x 의 코드가 실행되던 것은 애그리거트의 멤버(ddd,
hexagonal)와, `@expose` 도 `@service` 도 없는 엔티티입니다. 나머지는 컴파일되지 않았습니다. 그런 enum 이 든 여러 필드의 키도
Kotlin 과 `mapping: xml` 에서는 해당합니다. 애너테이션으로 매핑한 Java 는 이미 코드로 저장했습니다. **해당 없음:** `@db` 없는 enum, MyBatis 와 MongoDB.
**보이는 것:** 키에 코드(`WOD`)가 들어갑니다. 그 enum 의 다른 컬럼과 같고, DDL 이 처음부터 적던 타입입니다. 그동안 Hibernate 는
상수의 번호 `0` 을 저장했습니다. Hibernate 가 만든 테이블과 `mapping: xml` 의 DDL 이면 숫자 컬럼에, 그 밖의 스크립트로 만든 테이블이면 `VARCHAR` 에 글자로
들어 있습니다. 그 키를 담는 컬럼도 같습니다: 참조, 값 목록, 서브클래스 테이블, `@audited` 테이블. 새 코드는 이 행을 하나도
찾지 못합니다. 404 나 빈 목록이 나오고, 다른 행이 그 행을 가리키면 500(`Unknown Kind code: 0`)입니다.
**할 일:** 새 코드를 실행하기 전에 행에 코드를 넣습니다. `elcoreMigrationCheck`(Java 프로젝트용, Kotlin 은 빌드가 알립니다)가 컬럼과 함께 쓰는 데이터베이스에 맞는
SQL 을 보여 주고, 코드를 바꾸는 그 빌드도 한 번 같은 내용을 알립니다: `A key that is an enumeration is kept by its code from this
build on`. 할 일이 있는지는 `SELECT DISTINCT kind FROM topic` 으로 확인합니다. 번호가 나오면 바꿀 행이고 코드가 나오면 아닙니다. SQL 은 두 가지가
나오며, 컬럼의 타입으로 고릅니다. 숫자 컬럼용은 둘 다에 맞고, 글자 컬럼용은 더 짧습니다:

```sql
-- 글자 컬럼에 번호가 들어 있는 경우. 외래 키를 지우고, 끝나면 다시 만듭니다.
UPDATE topic SET kind = CASE kind WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END WHERE kind IN ('0', '1');
UPDATE remark SET topic_kind = CASE topic_kind WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END WHERE topic_kind IN ('0', '1');
-- 숫자 컬럼인 경우(PostgreSQL). 새 컬럼으로 바꾼 뒤 키와 외래 키를 다시 만듭니다.
ALTER TABLE topic ADD COLUMN kind_new VARCHAR(3);
UPDATE topic SET kind_new = CASE CAST(kind AS VARCHAR(10)) WHEN '0' THEN 'WOD' WHEN '1' THEN 'IRN' END;
ALTER TABLE topic DROP COLUMN kind CASCADE;
ALTER TABLE topic RENAME COLUMN kind_new TO kind;
ALTER TABLE topic ALTER COLUMN kind SET NOT NULL;
ALTER TABLE topic ADD PRIMARY KEY (kind);
```

번호는 행을 만들 때 enum 에 적힌 상수의 순서입니다. 그 뒤에 순서를 바꿨다면 번호를 고쳐서 실행하세요.
두 번 실행해도 됩니다. 코드가 다른 상수의 번호와 같을 때만 한 번이고, 그때는 SQL 에 그렇게 적혀 있습니다. 이 경우 PostgreSQL 은 짧은 SQL 을
키 중복으로 거절하므로 숫자 컬럼용만 나옵니다.
`ddl { migration = 'flyway' }` 를 쓰면 다음 마이그레이션의 검토할 변경에 주석으로 한 번 들어갑니다. 스키마는 바뀌지 않으므로
그 뒤의 마이그레이션에는 나오지 않습니다. `ddl-auto: update` 로는 해결되지 않습니다. Hibernate 6.6 은 시작할 때 컬럼을 글자 타입으로 바꾸고 번호는
그대로 둡니다. 숫자 컬럼용 SQL 은 이 상태에도 맞습니다. **3.0 의 동작:** 되돌리는 설정은 없습니다.

### `--` 뒤의 텍스트는 설명 (The text after -- is a description)

**누구:** 엔티티, DTO, enum, 포트, 메서드, 파라미터의 줄에서 `--` 뒤 텍스트에 DSL 어노테이션이 있는 모델: `note: string(60) -- not @readonly`,
`meta: entity -- was @expose once`. 가이드의 설명과 달리, `@` 가 있는 텍스트는 2.x 와 3.1.0-rc5 까지 줄의 나머지처럼 어노테이션으로 읽혔습니다. **해당 없음:** 주소
(`admin@acme.com`)처럼 DSL 단어가 아닌 `@`, 2.x 가 생성하는 코드(`output = 'v2'`).
**보이는 것:** 그런 줄마다 DSL 경고가 나오고, 이제 무엇이 아닌지 알려 줍니다: `[shop] Item meta: the text after -- is a description: @expose in it is not read (it was until 3.1.0-rc5), so Item
has no REST API by it. If it is meant, write it before the --, else without the @`. 그 단어가 하던 일은 코드에서 사라집니다: API, 가드, 컬럼. `elcoreMigrationCheck` 는 새 코드를 쓰기 전에
그 줄들을 나열하고, `elcoreValidate -Pstrict` 는 이 경고로 실패합니다.
**할 일:** 줄마다 확인합니다. 뜻한 어노테이션이면 `--` 앞에 씁니다 - 막거나 숨기는 것부터: `@access`, `@owner`, `@password`, `@encrypt`, `@readonly`,
`@writeonly`. 설명이면 `@` 없이 쓰면 경고도 없어집니다. `@` 가 있는 텍스트도 이제 다른 텍스트처럼 라벨입니다. 전에는 라벨이 아니었습니다.
**3.0 의 동작:** 되돌리는 설정은 없습니다.

### 레이어드 states: 명령과 읽기 전용 필드 (Layered states: commands and read-only fields)

**누구:** `states:` 와 서비스(`@expose` 또는 `@service`)가 있는 레이어드 엔티티(JPA, MyBatis, MongoDB; Java, Kotlin)
(#320). 3.0 은 경고만 하고 아무것도 쓰지 않았습니다. **보이는 것:** 전이마다 CoreService 에 `ship(id)` 가 생깁니다 - 행을 읽고
(404), `@access` 를 검사하고, 상태를 검사하고(409 `state.<Entity>.<field>.ship`), 전이하고, `@stamp` 시각을 넣고, 서비스가
오버라이드할 수 있는 빈 `onShip(entity)` 를 부르고, 저장합니다 - API 에는 `POST /{id}/ship` 이 생깁니다(GraphQL 이 켜져
있으면 GraphQL 뮤테이션, TypeScript 클라이언트에는 `canShip`/`ship`). `delete:` 는 삭제 전에 검사합니다(409 `state.<Entity>.<field>.delete`).
상태 필드와 `@stamp` 필드는 요청에서 읽기 전용입니다: 그것을 보내는 수정은 아무것도 바꾸지 않습니다.
쓰지 않는 것(경고가 알립니다): 명령이 매개변수를 받는 전이, 서비스가 없는 엔티티, `@readonly` 엔티티,
복합 키.
**할 일:** 수정으로 상태를 바꾸던 클라이언트는 대신 명령을 부릅니다. `delete:` 가 나열하지 않은 상태에서의 삭제는
거절됩니다. **3.0 의 동작:** 설정은 없습니다 - `states:` 를 적는 것이 선택입니다. `states:` 를 빼면 그 엔티티는
초기 상태도 받지 않습니다.
**3.0 에서 직접 쓴 생명주기** (첫째, 셋째, 마지막은 `elcoreMigrationCheck` 가 찾은 것을 나열합니다):
- `XxxService` 에 직접 쓴 `ship(String)`: 이제 CoreService 에 같은 이름의 메서드가 있습니다. 반환 타입이 다르거나 접근이 더 좁으면
  컴파일되지 않습니다. 같으면 오버라이드가 되어 생성된 검사가 실행되지 않습니다. 지우거나 이름을 바꾸세요;
- `POST .../{id}/ship` 을 받는 직접 쓴 컨트롤러: Spring 이 시작할 때 "Ambiguous mapping" 으로 멈춥니다. 둘 중 하나를 지우세요;
- DTO 에 상태를 넣고 저장하는 코드(`dto.setStatus(SHIPPED); update(dto)`): 호출은 돌아오지만 저장되지 않습니다. `ship(id)` 를 부르세요;
- 경고만 나던 `@stamp` 중 쓸 수 없는 것(`string` 필드, 초기 상태, 없는 상태)은 빌드를 멈춥니다;
- 상태 없이 저장된 행: 모든 전이와 삭제가 409 이고, 요청으로는 상태를 넣을 수 없습니다. 데이터베이스에서 고치세요:
  `UPDATE orders SET status = 'PLACED' WHERE status IS NULL;`

### 홀더를 읽는 사람에게 실리는 중첩 행 (Nested rows for the holder's readers)

**누구:** 다른 엔티티의 행 전체를 싣는 DTO(`product: Product @ManyToOne @dtype(ProductDTO)`)가 있는 3.0 코드(모든 모드, 언어,
아키텍처)로, 그 엔티티를 누구나 읽을 수는 없지만 홀더를 읽는 사람은 모두 읽을 수 있는 경우
(#321) - 둘 다 `read=MANAGER` 로 읽는 `Coverage` 와 그 `Product`. **보이는 것:** 단건 조회, 검색, 내보내기가 그 행을
답합니다(3.0 은 뺐습니다). TypeScript 타입과 정렬 경로에도 생깁니다. 생성, 수정, 명령, `me()`, 로그인은
그것을 `null` 로 답하고, 생성·수정에 보낸 행은 참조된 엔티티를 쓰지 않습니다. 식별자는 그대로입니다.
**할 일:** 클라이언트가 그 필드를 받아들이는지 확인합니다. **3.0 의 동작:** 도메인의 `env.yml` 에
`config: nestedRows: public` (도메인 전체). 3.0 에서 `nestedRows: readers` 를 적은 도메인은 바뀌는 것이 없고 그 줄을 빼도 됩니다.

### layered JPA DTO 의 임베디드 값 (Embedded values in layered JPA DTOs)

**누구:** 타입이 `@embeddable @dto` 이고 필드에 `@dtype` 이 없는 임베디드 값(`fromAddr: Address @Embedded`)이 있는
layered JPA (Java, Kotlin) (#484). **보이는 것:** 엔티티의 DTO 들이 그 필드를 embeddable 의 DTO 로 갖습니다:
`@dtype(AddressDTO)` 로 선언한 것처럼 `private AddressDTO fromAddr;` 이고, DTO 와 함께 검사되며(`@Valid`; `Address!` 처럼 필수면
생성에서 필수) 매퍼가 양쪽으로 복사합니다 - 응답에 실리고, 생성·수정 요청이 보낸 값이
저장됩니다. TypeScript 타입에도 생깁니다. 3.0 은 DTO 와 매퍼에서 아무 말 없이 뺐습니다 (`output = 'v2'` 도 그랬고, 이제는
2.x 처럼 DTO 쪽으로만 씁니다. 그 TypeScript 클라이언트에도 필드가 생깁니다). 엔티티가 없는 DTO(`addr: Address`)와
embeddable 자신의 DTO(`AddressDTO.geo`)도 그런 값을 같은 방식으로 담습니다. `@dto` 가 없는 `@embeddable` 은 계속 빠지고,
DSL 경고가 그렇게 말합니다: `[shop] Shipment.point is left out of ShipmentDTO: GeoPoint has no @dto`.
검색 DTO 는 바뀌지 않습니다. 점검이 그 필드들을 나열합니다.
수정은 보낸 부분을 저장된 값 안에 씁니다 - 명시한 `@dtype(AddressDTO)` 도 같습니다. 3.0 은 DTO 로 새로 만든 값으로 바꿨습니다:
수정이 보내지 않은 것은 남습니다 - skip-null 수정이 보내지 않은 부분, 응답에 없던 `@writeonly` 부분, 응답이 보여 준 그대로
다시 보낸 `@Mask` 부분. 다른 도메인의 embeddable 도 다시 쓰이고,
DDD·hexagonal 은 이제 그것을 양쪽으로 복사합니다 (3.0 은 어느 쪽으로도 복사하지 않았습니다).
**할 일:** 그런 필드를 DTO 나 매퍼에 손으로 넣었다면 그 사본을 지웁니다. 클라이언트가 그 필드를 받아들이는지
확인합니다. DTO 에는 `@AllArgsConstructor` 가 있어서, 모든 인자를 넘기는 손으로 쓴 `new ShipmentDTO(...)` 는 새 필드마다
인자가 하나씩 늘어납니다. `@dto` 가 없는 embeddable 을 담으려면 `@dto` 를 붙입니다. **3.0 의 동작:** 설정은 없습니다.
DDD, hexagonal, MyBatis, MongoDB 는 3.0 처럼 값 클래스를 담습니다.

### 검색 DTO 의 속성 (Search DTO properties)

**누구:** 검색 DTO 가 엔티티나 파일의 순서에 기대던 프로젝트(#376): 같은 `@extend` 부모를 둔 `@expose` 엔티티와
`@service` 엔티티, 또는 `@expose` 인 X 를 위해 DSL 에 적은 `@searchable(entity=X)` DTO.
**보이는 것:** `@expose` 형제보다 먼저 만들어지던 검색 DTO 는 부모의 필드를 얻습니다(매퍼의 `toSpec`,
TypeScript 타입); DSL 에 적고 X 의 것보다 뒤에 만들어지던 검색 DTO 는 자기 `@search` 가 없는 X 의 고유 필드를
잃습니다. 잃은 속성을 아직 보내는 요청은 거절되지 않습니다: 그 속성은 무시되므로 검색이 더 많은 행을 찾습니다.
**할 일 / 3.0 의 동작:** 고유 필드를 남기려면 엔티티에서 그 필드에 `@search` 를 줍니다(`price: int @search(eq)`).
부모의 필드를 빼려면 부모에서 `@searchBypass` 를 붙입니다(그러면 그 부모를 상속하는 엔티티의 모든 검색 DTO 에서,
`@expose` 의 것까지 빠집니다). 점검은 속성이 `.elasticore/generated-base.zip` 과 다른
검색 DTO 를 하나씩 나열합니다.

**누구:** `@expose` 엔티티의 DTO 에서 날짜 필드를 뺀 프로젝트(`--`, `@jsonignore`, 또는 DTO 에 아예 없는 경우)와, 그렇게 뺀 필드로 검색 결과를 정렬하는 프로젝트.
**보이는 것:** 검색 DTO 에 `birthFrom` 과 `birthTo` 대신 `birth` 가 있고, `--` 로 뺀 필드로 정렬하면 400 `no-such-property` 를 답합니다.
검색 DTO 를 바꾸는 빌드가 없어진 속성을 알려 줍니다. **할 일:** 화면이 기간으로 검색하면 엔티티에 `birth: date @search(between)` 을 쓰고,
그 필드로 정렬하면 DTO 에서 보여 줍니다.

### Kotlin 검색 DTO 가 Java 와 같은 것을 선언 (Kotlin search DTOs declare what the Java ones declare)

**누구:** JPA 위의 Kotlin(layered, DDD, hexagonal) 에서, 엔티티 고유의 필드를 `@dtype` 으로 선언하고 검색이 그 필드를
비교하는 경우: 열거형 - `@search(eq)`, `@search(in)`, `@expose` 가 끌어내는 동등 조건, 또는 다른 도메인의 열거형을 단
`status: OrderStatus @dtype(String)`. **보이는 것:** 검색 DTO 가 Java 와 같이 모델의 타입을 가집니다:
`var status: OrderStatus? = null` (3.0: `String?`). 바뀌지 않는 것: 값 없는 `@search`(`String`), `@search(isnull)`(`Boolean`),
`in` 으로 검색하는 리스트(`List<String>`), DSL 로 쓴 검색 DTO 가 스스로 선언한 필드, MyBatis·MongoDB 와 TypeScript
클라이언트; 엔티티 고유의 임베디드 값은 두 언어 모두 어느 검색 DTO 에도 없습니다. 다른 `@dtype` 을 단 기본 타입
(`int @dtype(Long)`) 도 같이 바뀌며, 그 DTO 매퍼는 3.0 에서 컴파일되지 않았습니다. **REST:** 요청은 열거형의 JSON 형태를
보냅니다 - 코드 열이 있는 열거형이면 이전처럼 그 코드, 곧 저장된 값(`"O"`); 열거형의 상수가 아닌 값은 3.0 에서 행을
찾지 못했고, 이제는 요청을 읽을 때 거절됩니다. **GraphQL**(켜져 있으면): 검색 입력의 속성이 3.0 의 `String` 대신
열거형의 GraphQL enum, 곧 상수 이름(`OPEN`) 입니다. **할 일:** 그 속성을 설정하는 Kotlin 코드는 모델의 타입을
설정합니다(`searchDTO.status = OrderStatus.OPEN`); GraphQL 클라이언트는 상수 이름을 보냅니다.
**3.0 의 동작:** 설정 없음.

### MyBatis·MongoDB 의 단어 검색 (Words search under MyBatis and MongoDB)

**누구:** 검색 DTO 필드에 `@search(words:...)` 가 있는 `mode: mybatis` 또는 `mode: mongo`
(`keyword: string(50) @search(words:name, description, category.name)`, `words:` 뒤에 공백 없이) (#410). **보이는 것:** 3.0 은 경고와 함께 조건을
빼서 검색창이 모든 행에 맞았습니다. 3.1 은 JPA 코드처럼 검색합니다 - 모든 단어가 경로 중 하나에 있어야 하고,
대소문자를 무시합니다(MyBatis 는 `LIKE`, MongoDB 는 정규식). 그 속성을 보내는 검색은 이제 좁혀집니다.
모드가 닿지 못하는 경로(MyBatis: 조인한 행의 관계나 컬렉션 행의 관계, MongoDB: 참조를 거치는 경로)는 DSL 경고이고
빠집니다. 남는 경로가 없으면 검색창이 아무것도 좁히지 않는다는 DSL 경고가 나옵니다. JPA 에서는 `@dtype` 으로 싣는 관계를
거치는 경로도 이제 검색합니다. **할 일:** 검색창을 쓰는 화면을 확인합니다.
**3.0 의 동작:** 설정은 없습니다.

### 철자가 틀린 애너테이션과 @relation (Misspelled annotations and @relation)

**누구:** ElastiCORE 가 읽지 않는 `@` 뒤의 단어가 있는 모델(#399), 또는 옛 가이드에서 복사한
`@relation(mappedBy=...)` (#403). **보이는 것:** DSL 경고 - `Category.description: @requird is not an annotation ElastiCORE reads - did
you mean @required?`, `@relation` 에는 `did you mean @OneToMany(mappedBy=...)?` (또는 `@OneToOne`). 생성되는 것은
바뀌지 않고 빌드도 계속되지만, `elcoreValidate -Pstrict` 는 이것으로 실패합니다.
**할 일:** 철자를 고칩니다 - 그러면 애너테이션이 적용되므로 생성 코드가 바뀝니다(`@required` 는 `NOT NULL`
컬럼과 `@NotNull`). `@relation` 은 한 번도 읽힌 적이 없습니다: 뜻한 것을 적거나(매핑이 바뀝니다 - 위의 `@OneToOne`
항목), 지금 생성되는 대로 두려면 지웁니다. **3.0 의 동작:** 개발자의 규칙 셋이 읽는 자기 단어는
도메인의 `env.yml` 이 `annotations:` 아래에 선언하면 경고하지 않습니다.

### 제거된 DSL: domainService, processManager, @specification (Removed DSL: domainService, processManager, @specification)

**누구:** `domainService:`, `processManager:`, `@specification` 또는 `namespace.processManager` 가 있는
ddd·헥사고날 프로젝트(#370). **보이는 것:** 어느 것도 생성되지 않습니다. 빌드는 통과하고, 각각에 대해
`[elcore3] DSL no longer read since 3.1 - remove it (a notice: -Pstrict does not count it):` 아래에 쓸 코드를 알려 주는 알림을
하나씩 출력합니다. 3.0 이 그것들을 위해 생성한 클래스 중 코드가 아직 쓰거나 상속하는 것은 남고(`... still uses it - kept`),
고친 것은 개발자의 것이 되며(`... it is yours now; delete it, or move what you wrote.`, 한 번만), 쓰이지 않고 고치지 않은 것은 지워집니다.
`src/main/ts/XxxSpecifications.ts` 는 개발자에게 넘겨집니다.
**할 일:** 대체 코드를 쓰고, 선언과 `namespace.processManager` 를 지웁니다(`namespace.domainService` 는
남깁니다). 남은 클래스는 아무도 쓰지 않게 된 뒤의 빌드에서 지워집니다. 도메인 서비스는 `domain.service` 패키지의
`@Service` 로 생성자에서 리포지토리 포트를 받습니다. 명세는 개발자 클래스의 static
`Predicate<Order> highValue()` 입니다. 프로세스 매니저는 리스너입니다 - 그 베이스가 하던 것을 옮겨 적습니다:

```java
@Component
public class LoyaltyListener {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)   // 핸들러가 쓰기를 할 때
    public void on(OrderPlaced event) { ... }
}
```

`fallbackExecution` 이 없으면 트랜잭션 밖에서 발행된 이벤트는 버려집니다. `REQUIRES_NEW` 가 없으면 커밋 뒤의 쓰기가
끝난 트랜잭션에 합류해 커밋되지 않습니다. 호출자의 트랜잭션 안에서 돌려면 평범한 `@EventListener` 를 씁니다.

### 루트 blueprint/env.yml (The root blueprint/env.yml)

**누구:** `src/main/resources/blueprint/env.yml` 이 있는 프로젝트(#248). 3.0 은 그 파일을 읽지 않았습니다. **보이는 것:** 그 키들이
그 폴더의 모든 도메인에 적용됩니다(각 도메인의 `env.yml` 이 우선). 빌드는
`[ElastiCORE] blueprint/env.yml: N settings inherited by M domains` 를 출력하고, `-PlistRules` 는 그 설정에 `*` 를 붙입니다.
거기 적은 `domainName` 과 `enable` 은 경고하고 무시합니다. **할 일:** 남아 있던 파일이라면 지우거나
옮깁니다. **3.0 의 동작:** 파일이 없으면 모든 도메인을 전처럼 읽습니다(`elasticore-env-guide.md` 1-1).

### fieldErrors: values 와 라벨 (fieldErrors: values and labels)

**누구:** `fieldErrors` 로 400 을 답하는 모든 3.0 애플리케이션(#398). **보이는 것:** 각 항목에 제약이 선언한 것인
`values` 가 생깁니다(`"values": {"max": 50}`). `{0}` 으로 쓴 개발자의 메시지(`Size.keyword={0}: up to {1}
characters`)는 속성 이름 대신 응답 언어의 필드 라벨을 말합니다. 매개변수 제약의 기본 메시지는
요청 언어로 나옵니다. TypeScript `ApiError` 에 `fieldValues` 가 생깁니다.
`<Domain>ApiErrors` 는 한 번만 생성됩니다: 고친 적 없는 것은 변경과 함께 다시 쓰이고, 고친 것은 핸들러마다 한 줄
변경(`elasticore-rule-guide.md`, 400 필드 검증)을 옮기기 전까지 `values` 없이 답합니다.
**3.0 의 동작:** `field`, `code`, `message` 를 읽는 클라이언트는 영향이 없습니다. `{0}` 에 속성 이름을 남기려면
메시지에서 Spring 방식으로 필드 이름을 정하거나(`keyword=keyword`), `spring.messages.use-code-as-default-message=true` 를 둡니다.

### TypeScript 클라이언트: XxxColumns (TypeScript client: XxxColumns)

**누구:** 코드와 라벨 말고도 컬럼이 있는 열거형의 TypeScript 클라이언트(#397). **보이는 것:** 그 열거형의 `.ts` 에
그 컬럼들을 값별로 담은 `XxxColumns` 가 생깁니다(`NotificationKindColumns[NotificationKind.COMMENT].mutable`).
이미 있던 것은 바뀌지 않습니다. 컬럼의 타입이 아닌 값은 `null` 이 되고 DSL 경고가 나옵니다. **할 일:** 없습니다. 화면에서
손으로 유지하던 목록은 이것을 읽게 바꿀 수 있습니다(`elasticore-dsl-guide.md`, "5. Enumeration 정의").

### 엔티티가 @abstract 클래스에서 물려받는 필드 (Fields an entity takes over from an @abstract class)

**대상:** `Base` 가 `@abstract` 인 `@extend(Base)` 엔티티. 3.0 코드의 모든 mode, 언어, 아키텍처에 해당합니다.
**보이는 것:** `Base` 의 필드가 엔티티에 직접 선언한 필드와 똑같이 동작합니다. 전에는 엔티티 자신의 필드만 보는
규칙이 있었고, 대부분 아무 말도 하지 않았습니다:

- `Base` 의 관계(`buyer: Buyer @ManyToOne`, `@OneToOne`, 구성원 목록)가 DTO, 검색 DTO, 클라이언트에 들어가고, 요청이 보낸
  값이 저장됩니다. 전에는 셋 어디에도 없었습니다: 생성은 200 으로 답하고 컬럼은 `NULL` 로 남았습니다.
  `Base` 를 상속하는 값 객체(`@embeddable @dto`)도 같습니다: 값이 놓인 자리마다 그 키가 저장됩니다. layered 에서는 위에 있는
  엔티티의 관계(`@extend(Engine)` 인 `Diesel` 과 `Engine.maker`)도 같습니다. `ddd` 와 `hexagonal` 에는 전부터 있었습니다.
  키(`buyerBuyerId`)를 보내던 클라이언트의 값이 이제 저장되고, 필수 관계(`buyer: Buyer!`)의 키는 꼭 보내야 합니다: 빠진 생성에는
  키 이름과 함께 400 으로 답합니다. 전에는 이런 엔티티의 생성이 모두 400 이었습니다(`A required value is missing.`).
- `states:` 가 `Base` 의 필드를 움직일 수 있고, `Base` 의 `@stamp`, `@snapshot`, `@compute` 가 채워집니다. 전에는 라이프사이클을
  뺀다는 DSL 경고가 나왔습니다. 이제 상태는 명령으로만 움직입니다: `PUT` 으로 상태를 바꾸던 클라이언트는
  명령(`POST /sale/1/close`)을 보냅니다. 명령이 없는 루트(`ddd` 와 `hexagonal` 에서 `meta:` 에 `@editable`)는
  전처럼 `PUT` 으로 상태를 받고, 빌드가 그렇게 알려 줍니다.
- `@signin` 이 `Base` 의 `@login` 과 `@password` 를 찾고, 로그인하는 엔티티의 테이블에서 로그인 값이 유일합니다.
- `ddd` 와 `hexagonal` 에서 `Base` 필드의 `@editable` 이 그 필드를 `PUT` 에 엽니다. 전에는 자기 `@editable` 필드가 없는 루트에
  `PUT` 이 없었습니다(405). 이제 `PUT` 이 생기고, 그런 필드만 받습니다.
- 자기 `@editable` 필드가 있는 루트는 아무 표시가 없는 `Base` 필드를 관계까지 전처럼 계속 받습니다. 직접 선언한 필드라면 표시가
  없을 때 거절합니다(422). 빌드가 그런 엔티티마다 한 번씩 필드를 알려 줍니다:
  `[Shop] Sale: PUT sets note, rank of the @abstract class above, which say no @editable - ...`.
- `ddd` 와 `hexagonal` 에서 `Base` 가 다른 루트를 가리키는 관계는 엔티티 자신의 관계처럼 식별자로 보관합니다: 엔티티와
  DTO 에 `buyerId`. 컬럼은 그대로입니다. 없는 행을 가리키는 키에는 404 로 답합니다(`reference.Sale.buyer`).

**할 일:** diff 에서 이런 엔티티의 DTO 를 보고, API 에 두지 않을 관계에 표시를 하십시오(`@readonly`, `@access(admin)`, 또는
직접 쓴 DTO 에 `buyer: --`). 빌드가 `PUT` 이 바꾸는 필드를 알려 주면, 계속 받으려면 `Base` 의 그 필드에 `@editable` 을, 막으려면 `@readonly`
를 붙입니다. 통과하던 `-Pstrict` 빌드는 이 경고를 해결할 때까지 멈춥니다. layered 에서 `@abstract` 클래스에 `@snapshot` 이나 `@compute` 가
있을 때도 그렇습니다: 이 둘은 `ddd` 와 `hexagonal` 만 계산합니다. 직접 쓴 코드는 그대로 컴파일되고 동작합니다: `getBuyer()`, `buyer` 를 쓰는 JPQL 이나 `Specification`, `buyerId` 도 함께 넣는 `setBuyer(buyer)`. 이
메서드는 deprecated 이고 3.1 다음에 없어집니다: `setBuyerId(buyer.getBuyerId())` 를 쓰십시오. `setBuyerId` 로 다른 키를 넣으면
행을 다시 읽을 때까지 `getBuyer()` 는 `null` 입니다. 애그리거트마다 다르게 보이는 관계(`Base` 가
그 buyer 의 구성원의 부모이기도 할 때)는 `@objectref` 처럼 객체로 남습니다. 직접 쓴 DTO 가 키를 이름으로 적은 관계(`buyerBuyerId: long
@ref(buyer.buyerId)`)도 객체로 남고, 그 줄은 그대로 동작합니다. `buyerId` 로 바꾸려면 그 줄을 지우십시오.

### 애플리케이션이 쓰지 않는 라이브러리 (Libraries the application does not use)

3.1.0-rc7 부터 Gradle 플러그인은 Guava, JavaParser, java-diff-utils 를 애플리케이션의 런타임 클래스패스에 넣지 않습니다.
블루프린트에 HTTP 포트가 없으면 WebFlux, Netty, `jackson-dataformat-xml` 도 넣지 않습니다
(`elasticore-env-guide.md` 3-2). 생성되는 코드는 같습니다.

- **직접 쓴 코드나 다른 라이브러리가 이 중 하나를 쓰는데** 빌드에 적혀 있지 않으면 적으세요. 없으면 쓰는 곳에서
  `NoClassDefFoundError` 가 납니다.
- **API 를 XML 로 읽는 클라이언트가 있으면**: Spring MVC 는 `jackson-dataformat-xml` 이 우연히 있어서 XML 로 답했습니다.
  유지하려면 직접 적으세요. 없으면 `Accept: application/xml` 은 406 을 답합니다.
- **직접 만든 생성 태스크**(`JavaExec`)가 애플리케이션의 `runtimeClasspath` 로 돌면: 플러그인의 `elcore3` 를 쓰세요.

### 이전 3.0 에서 올릴 때 (From a 3.0 before 3.0.261220)

이 장은 3.1 을 마지막 3.0 과 비교합니다. 3.0.261207 이나 그 이전에서 올리면 다음도 바뀝니다:

- HTTP 포트의 `void` 메서드는 모든 4xx·5xx 에서 `HttpPortException` 을 던집니다. `DELETE` 의 404 가 "이미 없음" 이라면 잡아서 `getStatusCode()` 를 확인하세요.
- 주소가 없는 포트는 `shop.NoUrlPort.url is not set` 으로 실패합니다. 전에는 자기 호스트의 80 포트를 불렀습니다.
- 폼 전송은 JSON 의 이름, enum 코드, 숫자로 보내고, 목록은 항목마다 필드 하나로 보냅니다. 다른 형태로 보내려면 DTO 대신 `MultiValueMap` 을 받으세요.
- `namespace.control` 도 `namespace.base` 도 없는 도메인에는 REST 컨트롤러가 생기지 않습니다. API 를 제공하려면 `namespace.control` 을 적으세요.
- `BadRequestException` 은 받는 처리기가 없으면 400 입니다. 전에는 500 이었습니다.
- `Mapper.of` 와 `JoinSpec.findAll(em, dto)` 는 다른 클래스의 enum 에 같은 이름의 상수를(없으면 null 을) 넣고, 목록은 항목마다 넘깁니다.
- `elcoreValidate -Pstrict` 는 새 경고에서 실패합니다: 보이는 것과 다르게 읽히는 타입(`decimal(10, 2)`)과 읽을 수 없는 `@invariant`.
- `@search(isnull)` 은 더 이상 권장하지 않습니다. 대신 쓸 `@searchFlag` 를 빌드가 알려 줍니다.
- 3.0.261207 이전: `pageSize` 가 1000 을 넘으면 400 입니다(`@expose(maxPageSize=N)`, `config: maxPageSize`). 3.0.261124 이전: 응답에 없는 속성으로 정렬해도 400 입니다.

### 작은 변경 (Smaller changes)

- **폼 전송의 날짜** (The dates of a form post): 포트가 폼으로 보내는 `datetime` 은 JSON 과 같은 형식 `paidAt=2026-12-12 10:15:30` 입니다. 3.0 은 `2026-12-12T10:15:30.123` 을 보냈습니다. `@format` 이 있는
  `date` 는 그 형식으로, `time` 은 초까지 보냅니다. 런타임 라이브러리만 올려도 바뀝니다. 받는 쪽이 옛 형식을 원하면 필드에 `@format` 을 적거나 `MultiValueMap` 을 보내세요.
- `@encrypt` 필드로 정렬하면 400 입니다(#545): 그 컬럼에는 읽는 사람이 알 수 있는 순서가 없습니다.
- `dto @searchable(X)` 와 일반 `entity @dto` 의 검색 DTO 는 X 를 보는 것으로 다룹니다(#492): X 의 정렬 목록에 없는 정렬은 400 이고, X 의 `@sort` 가 기본 순서이며, X 의 암호화된 필드를
  검색하거나 거쳐 가는 검색은 빌드를 멈춥니다.
- 2.x 호환 규칙 세트(`publisher.rules: [jpa-springboot]`)는 `@embeddable` 의 `to<X>DTOList`·`to<X>List` 를 쓰지 않습니다. 그것을 부르던 코드는 목록을 직접 변환합니다.
- Ossie 내보내기: 한 데이터베이스만 읽는 식(`@formula` 의 서브쿼리)은 `dialects` 가 아니라 `nonportable_dialects` 아래에 들어갑니다.
- `mappedBy` 없이 적은 엔티티 목록은 그 엔티티가 되가리키면(`articles: List<Article>`, Article 에 `board: Board`) 2.x 처럼 그 필드로 읽고, 빌드가 알려 줍니다.
  3.0 과 rc6 이전의 3.1.0 후보는 그 짝을 별도 테이블에 저장했습니다. 그 테이블에만 있는 행이 있으면 먼저 옮기거나, `@jpa:JoinTable` 로 유지하세요.
- **반올림되어 저장된 decimal 코드** (Rows with a rounded decimal code. JPA 에서 enum 의 `@db` 필드가 `decimal` 이고 소수점 아래가 두 자리보다 긴 코드, `new java.math.BigDecimal("2.2525")`): 컬럼이 `code: decimal(9,4)` 일 때도
  `DECIMAL(38,2)` 였습니다. 행은 `2.25` 로 저장됐고, 읽을 때마다 500 이 났습니다. 이제 생성되는 컬럼에는 모든 코드가 들어갑니다. 필드가 코드보다 짧으면 써야 할 타입을 경고로 알려 줍니다.
  데이터베이스의 컬럼을 바꾸고 행을 고치세요. 컬럼을 그대로 두면 새 행도 반올림됩니다. H2 와 PostgreSQL: `ALTER TABLE item ALTER COLUMN rate SET DATA TYPE DECIMAL(9,4);`,
  `UPDATE item SET rate = 2.2525 WHERE rate = 2.25;`. `ddl { migration = 'flyway' }` 의 마이그레이션에는 앞의 문장이 검토용 주석으로 들어 있습니다. 두 코드가 같은 수로 반올림됐다면 행만 보고는
  어느 것이었는지 알 수 없습니다. MyBatis 는 그런 행을 쓸 수 없었고, MongoDB 는 모든 자릿수를 저장합니다.
- **DB 포트가 enum 으로 쓴 행** (`meta: dbms` 인 `port:`, 3.0 과 지금까지의 3.1): `@db(...)` 로 저장하는 enum 을 파라미터로 받는 `UPDATE`·`INSERT` 가 코드 대신 상수의 순번(JPA: 0, 1)이나
  이름(MyBatis)을 저장했고, 그런 행을 읽으면 500 이 납니다. 새 코드는 코드를 저장하지만, 이미 있는 행을 고치지는 않습니다. `OPEN: OPN`, `SHUT: SHT` 라면
  `SELECT * FROM item WHERE status NOT IN ('OPN', 'SHT')` 로 찾고, `UPDATE item SET status = 'OPN' WHERE status IN ('0', 'OPEN')` 와 `... 'SHT' WHERE status IN ('1', 'SHUT')` 로 고칩니다. `boolean` 코드와
  순번과 겹치는 숫자(1, 2)는 행만 보고는 알 수 없습니다: JPA 에서는 코드와 상관없이 둘째 상수가 `true` 로 저장됐습니다.
- `@ManyToOne` 필드의 `@cascade` 에는 DSL 경고가 나옵니다. 3.0 에서도 cascade 는 없었습니다. 참조에 키가 없는 요청은 500 이거나, 행을 잃고도 200 이었는데
  이제 400(`reference-incomplete`)입니다. layered JPA 에서는 키 없이 객체로 보낸 참조가 모두 그렇습니다. 키를 보내거나 `@OneToOne` 으로 모델링하세요.
- `@default` 가 있는 필드(3.0.261221 이후의 3.0 릴리스도 같음): 엔티티의 DTO 는 빈 채로 시작하고, 기본값은 행을 만들 때
  들어갑니다. 필드를 보내지 않은 수정은 저장된 값을 그대로 둡니다. 전에는 기본값으로 덮어썼으니, 일부 필드만 보내는 수정이 지나간
  행을 확인하세요. `new ItemDTO().getStock()` 은 `null` 이고, Kotlin 의 필수 필드는 `Int?` 로 선언됩니다: 새 DTO 에서
  기본값을 읽던 코드는 엔티티에서 읽습니다(`elasticore-annotation-guide.md` 의 "@default").
- JPA 에서 양 끝을 준 `date` 검색(같은 릴리스들): `To` 다음 날의 행이 더는 답에 들어가지 않습니다. 이를 피하려고 `To` 를
  하루 앞당겨 보내던 쪽은 그 처리를 뺍니다.
- `./gradlew elcore`(같은 릴리스들)는 빌드가 생성하는 코드를 생성합니다. 전에는 모든 프로젝트에서 2.x 생성기였습니다. 손으로 쓴
  `elcore` 태스크는 3.0 코드가 있는 프로젝트에서 멈추고 그렇게 알립니다: 플러그인의 태스크를 씁니다.
- JPA 를 쓰는 layered DTO 에서 관계된 행의 필드(`buyerTitle @ref(buyer.title)`)는 그 행의 API 가 받는 것만 씁니다. 이제 읽기만
  하는 필드는 `elasticore-annotation-guide.md` 의 "@ref(fieldPath)" 에 있습니다. 그런 필드를 다른 DTO 의 이름으로 바꾸던
  클라이언트는 그 행의 API 로 보냅니다.
- 이런 필드는 요청이 관계를 그대로 둘 때만 씁니다. 관계와 필드를 한 번에 바꾸는 요청(`buyerNo: 2, buyerTitle: "..."`)과 필드를 넣은
  생성 요청은 이제 관계된 행을 바꾸지 않습니다. 그 행의 API 로 바꾸세요. 전에는 판매를 읽은 그대로 `buyerNo` 만 2 로 바꿔
  보내면 구매자 2 의 이름이 구매자 1 의 이름으로 바뀌었습니다. 이런 필드 옆에서 다른 행을 고를 수 있는 화면이 있다면, 그렇게 바뀐
  행이 있는지 확인하세요.
- JPA 의 네이티브 쿼리(`repository:` 의 `nativeQuery: true`, 직접 쓴 `@Query(nativeQuery = true)`)가 모든 Spring Boot 버전에서
  동작합니다. 전에는 네이티브 쿼리가 있는 애플리케이션이 3.4 이상에서 시작하지 못했고(`NoSuchFieldError: allowComplexParsing`,
  4.1 은 `NoSuchMethodError`), 3.3 에서는 그 쿼리를 부를 때 실패했습니다. `elasticore-base` 가 JSqlParser 4.0 을 함께 가져왔고,
  Spring Data 는 클래스패스에 있는 JSqlParser 로 네이티브 쿼리를 읽기 때문입니다. 이제 가져오지 않으니, 이 때문에 넣은 `exclude` 는
  지워도 됩니다. JSqlParser 가 없으면, 직접 쓴 네이티브 `@Query` 에 `WITH`, `UNION`, `SELECT DISTINCT s.*`, `FROM` 의 서브쿼리,
  서브쿼리 안의 `ORDER BY` 가 있을 때 Spring Data 가 페이지 전체 건수를 구하지 못해 호출이 SQL 오류로 실패합니다. `countQuery` 를
  적거나, 쓰는 Spring Data 에 맞는 버전의 `com.github.jsqlparser:jsqlparser` 를 넣습니다(3.3 은 4.9, 3.5 는 5.2, 4.0 과 4.1 은 5.3).
- JPA 에서 `pageable: true` 인 `repository:` 의 네이티브 쿼리는 DSL 가이드대로 `Pageable` 을 마지막 파라미터로 받습니다. 3.0 은 이것을
  빠뜨렸습니다: `Page` 를 답하는 쿼리가 있으면 애플리케이션이 시작하지 못했고, `List` 를 답하는 쿼리는 모든 행을 답했습니다. 그런 메서드를
  부르는 코드는 `PageRequest.of(0, 20)` 을, 모든 행이 필요하면 `Pageable.unpaged()` 를 넘깁니다. 아니면 DSL 에서 `pageable: true` 를
  뺍니다. `List` 를 답하는 DTO 투영도 같습니다. 호출하면 실패하는 네이티브 쿼리에는 새 DSL 경고가 나옵니다(DSL 가이드, "Repository 정의").
  그래서 그런 쿼리를 고치기 전에는 `elcoreValidate -Pstrict` 가 실패합니다.
- DSL 경고와 모델 점검 실패는 블루프린트 파일과 줄로 시작하고(#527), `validate.md` 에 경고 목록이 나옵니다.
  `[domain]` 으로 시작하는 줄을 찾던 스크립트는 `file.yml:12: ` 뒤에서 찾거나 `validate.json` 을 읽습니다.
- `ossie-export`: `elcoreValidate` 가 `semantic_model.yml` 도 다른 생성 파일처럼 점검합니다. 최신이 아니면 실패하고, `-Pstrict` 는
  내보내기의 경고(`[ossie] ...`)에도 실패합니다. 전에는 빌드가 출력만 하고 어느 점검도 세지 않았습니다. 파일을 다시 생성해 커밋하고,
  경고는 가리키는 곳(`@writeonly` 를 붙인 키 등)을 고치거나 `-Pstrict` 없이 점검합니다.
- JPA 의 `updateBySpecification(dto, searchDTO)` 는 검색 DTO 에 조건이 하나도 없으면 모든 행을 수정했습니다. 이제 MyBatis,
  MongoDB 처럼 거절합니다: `IllegalArgumentException: Update condition is missing. Full table update is not allowed.` 이 메서드는
  직접 쓴 코드만 부릅니다. 정말 모든 행을 수정하려면 그렇게 적습니다: `updateBySpecification(dto, (r, q, cb) -> cb.conjunction())`,
  Kotlin 은 `updateBySpecification(dto, Specification { _, _, cb -> cb.conjunction() })`.
- 직접 쓴 어노테이션이 컬럼을 정하는 조인 테이블(`@jpa:JoinTable(name = ..., joinColumns = ..., inverseJoinColumns = ...)`)과 프로젝트
  DDL: DDL 에 Hibernate 의 기본 이름이 들어가서, 그 DDL 로 만든 DB 에는 애플리케이션이 쓰는 컬럼이 없었습니다. 이제 그 이름이
  들어가고, `ddl { migration }` 이면 다음 마이그레이션이 컬럼을 더합니다. 애플리케이션을 띄우려고 그 컬럼을 직접 더해 두었다면
  이 `ADD COLUMN` 이 실패합니다: 마이그레이션에서 그 테이블의 문장을 빼고, `schema-state.json` 은 그대로 둡니다.
- 도메인 안에서 두 번 선언한 이름은 두 위치를 담은 DSL 경고가 되고, `elcoreValidate -Pstrict` 는 실패합니다. 두 파일에 있는
  엔티티, 한 파일에 두 번 쓴 `fields:` 나 필드가 그렇습니다. 전에도 둘 중 하나는 아무 말 없이 빠졌고, 생성 코드는 바뀌지
  않습니다. 둘을 합치거나 하나의 이름을 바꿉니다(`elasticore-dsl-guide.md` 1장). 대소문자만 다른 이름도 Windows 와 macOS 에서
  소스 파일 하나가 되거나(`Order`, `order`) getter 가 하나뿐인 두 필드이면 실패합니다.
- JPA 의 ddd 와 hexagonal, 다른 엔티티가 상속하는 루트: **`@jpa:Inheritance` 와 함께 적은** `@jpa:DiscriminatorColumn(name = "kind")` 과 `@jpa:DiscriminatorValue("P")` 는
  이제 적은 대로 동작합니다. 전에는 JPA 가 읽지 않는 자리에 생성되어, 행에는 `dtype` 컬럼과 엔티티 이름이 들어 있고 `JOINED` 에서는 둘 다 없습니다. 행을 바꿀 문장을 빌드가 한 번 출력합니다
  (`ALTER TABLE vessel RENAME COLUMN dtype TO kind; UPDATE vessel SET kind = 'P' WHERE kind = 'Vessel'`).
  애플리케이션을 시작하기 전에 실행하거나, 다음 마이그레이션 파일의 `ADD COLUMN` 대신 써 넣으세요.
- **`@jpa:Inheritance` 없이** 적은 두 어노테이션은 전과 같이 JPA 가 읽지 않으며, 새 DSL 경고가 이를 알려 줍니다. 행의 `dtype` 컬럼과 엔티티 이름은
  그대로이므로 업그레이드할 때 실행할 문장은 없습니다. DSL 에 적은 이름을 쓰려면 경고에 나온 문장(이름 변경과 값 변경)을 먼저 실행하고,
  두 어노테이션 옆에 `@jpa:Inheritance(strategy = InheritanceType.SINGLE_TABLE)` 을 적으세요.
  셋이 함께 있을 때만 JPA 가 읽는 클래스로 옮겨집니다. `ddl-auto: update` 는 컬럼 이름을 바꾸지 않습니다.
- JPA: `@jpa:` 로 적은 클래스 어노테이션(`@jpa:Where`, `@jpa:SQLRestriction`, `@jpa:SQLDelete`, `@jpa:Immutable`, `@jpa:Cache` 등)을 Hibernate 가
  읽는 자리인 엔티티 클래스에 씁니다. 그래서 두 가지가 바뀝니다. ddd 와 hexagonal 에서는 생성되는 `NoteBase` 에 있던 것이 `Note` 로
  옮겨집니다(행 필터는 두 클래스에 모두 있습니다). 그리고 모든 아키텍처에서 엔티티에 `@abstract` 부모의 행 필터와 `@Immutable`, `@OptimisticLocking`, `@Cache`,
  `@Cacheable`, `@Check`, `@Synchronize` 가 적용됩니다. 키가 있는 부모에서 2.x 코드가 하던 것과 같습니다. Spring Boot 3 에서는
  업그레이드한 뒤 이런 엔티티의 행이 줄어듭니다: 필터에 걸러지는 행은 목록, 검색, 건수에 나오지 않고, 키로 읽으면 404 입니다. 행이 더 나오는
  엔티티는 없습니다. `gone = 0` 같은 필터는 컬럼이 `NULL` 인 행도 거릅니다: 업그레이드하기 전에 그런 행이 있는지 세어 보세요
  (`SELECT count(*) FROM note WHERE gone IS NULL`). Spring Boot 4 에서는 행 필터가 전에도 적용되었고, 나머지는 여기 적은 대로 바뀝니다. 삭제는 `@SQLDelete` 의 문장을
  실행하고, `@Immutable` 인 행은 수정되지 않습니다. `Note` 는 개발자의 클래스입니다: 빌드가 그 줄을 병합해 넣고, 없는 동안에는 붙여 넣을
  줄을 경고로 알립니다. 그 행이 계속 나와야 하는 엔티티가 있으면 부모에서 필터를 빼고, 필요한 엔티티마다
  적습니다.
- JPA: 행 필터에 걸러지는 행을 참조하는 행(`Card` 나 그 부모에 `@jpa:SQLRestriction` 이 있을 때의 `Loan.card`)은 키만 나오고 `card` 는 빠진 채로
  응답에 나오며, 수정할 수 있습니다. 값 객체 안의 참조도 같습니다(ddd 와 hexagonal 에서는 응답에 키 없이: env 가이드 6-9). 걸러지는 행으로 참조를 바꾸면 404 입니다(`reference.Loan.card`). 전에는 이런 행을 키로 읽으면 404 였고,
  하나만 있어도 검색 페이지 전체가 실패했습니다(404 또는 500): Spring Boot 4 의 ddd 와 hexagonal(`Card` 가 `@editable` 이면 3 에서도), 그리고 필수 참조(`Card!`)가 있는 layered 에서 그랬습니다. layered 에서 참조를 읽는 방식은 전과 같습니다.
  클래스에는 같은 컬럼이 읽기 전용으로 하나 더 생깁니다. getter 는 없습니다: `card$cardId`. 빌드가 개발자의 클래스에 병합해 넣고, 런타임의 리스너 `HiddenKeys` 가 관리합니다(env 가이드 6-9). 런타임 사본을 쓰면(`runtimePackages`) 이 클래스와 서비스 파일도 가져옵니다(rule 가이드).
  **직접 작성한 코드**는 전에 받지 못하던 `Loan` 을 받게 됩니다. 필수 참조(`Card!`)가 가리키는 `Card` 가 걸러졌을 때입니다. layered 에서는 모든 `em.find` 와 쿼리에서 나옵니다. ddd 와 hexagonal 에서는 `left join fetch l.card`(전에는 `FetchNotFoundException`), 그리고
  `card` 의 엔티티 그래프를 준 `em.find` 와 쿼리(전에는 빠졌습니다)에서 나오고, Kotlin 에서 `Card` 에 다른 엔티티를 가리키는 참조가 있으면 모든 `em.find` 와 쿼리에서 나옵니다. 이때 `loan.getCard()` 는 `null` 이므로 쓰기 전에 확인하세요. `Loan` 과 함께 읽지 않았다면(Java 의 ddd 와
  hexagonal) 전과 같이 프록시이고, 처음 쓸 때 `EntityNotFoundException` 이 납니다. 키는 ddd 와 hexagonal 에서는 `loan.getCardId()`, JPQL 에서는 어디서나 `l.card.cardId` 입니다. `join fetch l.card` 와 `l.card.name` 같은 경로는 전과 같이 그 `Loan` 을 뺍니다.
  layered 에서 `Loan` 에 `@dynamicupdate(false)` 를 적었거나 프로젝트의 규칙으로 `@DynamicUpdate` 를 뺐다면 **저장된 행을 확인하세요**: 이런 `Loan` 을
  수정할 때마다 참조가 `NULL` 로 저장되었습니다. 값 객체 안의 참조(`Place.keeper`)는 그 값을 바꿀 때마다 그랬습니다. `SELECT * FROM loan WHERE card_card_id IS NULL` 로 참조가 없는 행을 찾고, 원래 있었는지는 백업에서 확인합니다.
- JPA: 행을 삭제하면 그 행을 가리키는, 필터에 걸러지는 행도 함께 삭제됩니다: `@onDelete(cascade)` 로 가리키는 행과 그 행의 멤버가 다른 행과 똑같이 삭제됩니다. layered 에서는 지금까지 외래 키가 이런
  삭제를 막았습니다(409 `referenced`). `@onDelete(restrict)` 는 걸러지는 행까지 세고 몇 개가 걸러지는지 알려 줍니다. 그 행을 남기려면 `setNull` 이나 `restrict` 를 적습니다.
- 공백이나 제어 문자만 있는 검색어는 이제 모든 저장소와 언어에서 조건이 없는 것으로 봅니다. 검색에서는 그 조건이 빠지고,
  그런 검색으로 수정하면 거절합니다. 그전에는 JPA 가 제어 문자를, MyBatis 와 MongoDB(Java)가 줄바꿈 없는 공백과 전각
  공백을 값으로 보았습니다. 문자열을 검색하는 매퍼, MyBatis XML, MongoDB 리포지토리에서 그 줄이 바뀝니다.
- 그 자리에서 아무것도 읽지 않는 단어, 키, 섹션, 설정은 DSL 경고가 됩니다. 가리키는 것이 없는 이름도 그렇습니다(없는 엔티티의 `methods:`, 엔티티에
  없는 `@searchable` 필드). `elcoreValidate -Pstrict` 는 실패합니다. 전에도 아무 일을 하지 않던 것이라 생성 코드는 바뀌지 않습니다. 빼거나,
  경고가 알려 주는 대로 적습니다(어노테이션 가이드 첫머리, `elasticore-dsl-guide.md` 1장).
- JPA: 생성, 수정, 명령이 저장된 행을 그대로 답합니다: 새 `version`, `@updatable(false)` 필드의 저장된 값, 자릿수를 갖춘
  소수(`2.00`). 전에는 수정이 이전 버전을 답해서, 그 응답을 그대로 다시 보내면 409 였습니다. SQL 문장은 늘지 않고,
  `@formula` 가 있는 엔티티만 `SELECT` 가 하나 늘어납니다. `PUT /batch` 는 행들을 한 문장으로 읽습니다. 직접 연 긴 트랜잭션 안에서 부른
  서비스(여러 행을 저장하는 가져오기 등)는 응답을 만들려고 flush 하지 않으므로, 전처럼 이전 버전과 보낸 자릿수를 답합니다.
- 행의 키가 없는 `PUT` 은 모든 저장소에서 400 입니다(`code: key.required`). 전에는 JPA 에서 500, MyBatis 와 MongoDB 에서 404 였습니다. `PUT /batch` 의
  행들 가운데 `null` 이 있어도 400 입니다(`code: row.required`).
- JPA 의 Kotlin: 엔티티가 클래스, 프로퍼티, 함수에 `open` 을 직접 씁니다. 전에는 all-open 플러그인에 맡겼습니다. 참조와 멤버 목록은
  `final var ... private set` 대신 protected setter 를 가진 open 프로퍼티입니다. Hibernate 는 final getter 가 있는 클래스의 프록시를
  만들지 않고 그 행을 가리키는 참조를 바로 읽었습니다. ddd 와 hexagonal 에서는 다른 엔티티를 참조하는 엔티티가 모두 그랬고,
  all-open 플러그인이 없는 빌드에서는 모든 엔티티가 그랬습니다. 이제 Java 처럼 지연 참조입니다. 20 행 한 페이지에 최대 62 개이던
  문장이 22 개로, 응답에 참조한 행의 값이 없으면 2 개로 줄어듭니다.
  - 직접 쓴 코드가 그 클래스나 상위 클래스에 있으면 베이스까지 그대로 남아 전처럼 동작합니다. 그런 클래스는 빌드마다 알림 하나에
    모두 나오고, `-Pstrict` 는 이 알림을 세지 않습니다. 그 클래스를 가리키는 참조는 계속 바로 읽습니다. 바꾸려면 규칙 가이드의 "엔티티 클래스에 직접 쓴 코드" 에서 프록시 뒤에서
    결과가 달라지는 코드를 확인한 뒤 `open class Card` 로 바꾸고, 직접 쓴 멤버 앞에도 `open` 을 쓰세요.
  - 트랜잭션이 끝난 뒤 그런 참조를 읽는 직접 쓴 코드는 우연히 값을 얻고 있었고, 이제 `LazyInitializationException` 을 만납니다. 찾으려면
    올리기 **전에** 애플리케이션을 한 번 시작하세요. 로그의 `HHH000305: Could not create proxy factory for:<클래스>` 마다 참조가 지연으로
    바뀌는 엔티티가 하나씩 있습니다(all-open 플러그인이 없는 빌드에서는 모든 엔티티가 바뀌고, 로그에는 아무것도 없습니다).
    그 타입의 프로퍼티를 `@Transactional` 메서드 밖에서 읽는 곳을 보세요: 커밋 뒤의 리스너와
    `@Async` 리스너, 스케줄러, `NOT_SUPPORTED` 메서드, 그리고 `spring.jpa.open-in-view: false` 이면 직접 쓴 컨트롤러입니다.
    트랜잭션 안에서 읽거나 직접 쓴 쿼리의 `join fetch` 로 함께 읽으세요. 생성된 코드는 거기서 읽지 않습니다.
  - 그 밖의 직접 쓴 코드에서 열린 엔티티의 참조는 Hibernate 가 만든 클래스입니다.
    `card::class` 와 `card.javaClass` 를 찾아 `card is Card` 로 바꾸세요. 이것은 참입니다. 다른 엔티티가 상속하는, 행이 있는 엔티티의
    참조는 계속 행 자체이고(`pay is CardPay`), 전처럼 바로 읽습니다.
  - 참조를 출력하는 로그(`"$card"`), 그리고 프로퍼티를 읽는 직접 쓴 `equals`, `hashCode`, `toString` 은 행을 읽습니다. 문장이 하나 더
    나가고, 트랜잭션이 끝난 뒤에는 `LazyInitializationException` 이 납니다. 키(`card.cardId`)는 읽지 않고도 있습니다. 직접 쓴 컨트롤러가
    엔티티를 JSON 으로 답하면 프록시도 함께 나갑니다. DTO 로 답하세요.
- 검색의 페이지 거절(#469): 0 보다 작은 페이지 번호, 1 보다 작거나 검색의 상한보다 큰 페이지 크기는 `bad-request` 대신
  `code: page.number-min`, `page.size-min`, `page.size-max` 로 답합니다. 상태(400), 제목, 영어 `detail` 은
  그대로입니다. 거기서 `bad-request` 로 분기하던 클라이언트는 새 코드를 봐야 합니다.
- MyBatis: DDL 이 `@OneToOne` 의 키 컬럼을 JPA 처럼 유일하게 만듭니다
  (`CREATE UNIQUE INDEX uk_customer_vip_profile_profile_id ...`). 같은 키를 가진 두 번째 행은 409 로 답합니다. 다음 마이그레이션이 이
  인덱스를 만들며, 두 행이 키를 함께 쓰고 있으면 실패합니다. 먼저 확인하세요: `SELECT vip_profile_profile_id FROM customer GROUP BY
  vip_profile_profile_id HAVING COUNT(vip_profile_profile_id) > 1`. 여러 행이 함께 가리키는 관계는 `@ManyToOne` 입니다.
- 이미 있는 로그인 값으로 가입하거나 그런 값으로 수정하면, 저장하기 전에 409 와 `code` `already-exists` 로 답합니다(전에는 `unique` 였으니 그 값으로 분기하는 클라이언트를 고치십시오. 동시에 들어온 두 요청은 지금도 `unique` 입니다). 모든 저장소에서 같습니다.
  동시에 들어온 두 요청을 막는 유일 인덱스는 MyBatis(`CREATE UNIQUE INDEX uk_customer_login ...`)와 `@abstract` 클래스의 `@login` 에
  새로 생겼습니다. 새 테이블에는 바로 만들고, 이미 있는 테이블이면 다음 마이그레이션에 검토용 주석으로 들어갑니다: 두 행이 같은 로그인
  값을 가지면 실패하기 때문입니다. 먼저 보십시오: `SELECT login FROM customer GROUP BY login HAVING COUNT(login) > 1`. 두 행이 가진
  로그인 값으로는 아무도 로그인하지 못합니다: 둘 다 401 입니다. 어느 행이 본인의 것인지 확인하고(먼저 만든 행, 주문이 있는 행), 다른
  행에는 다른 로그인 값을 주거나 지운 뒤, 주석을 푸십시오. 직접 `@unique` 를 붙인 로그인 필드의 인덱스는 다른 필드처럼 바로 실행됩니다.
  MongoDB: 같은 로그인 값을 가진 문서가 없을 때 로그인 필드에 `@unique` 를 붙이십시오. 빌드가 그런 문서를 찾는 조회문과 함께 알려
  줍니다(env 가이드, MongoDB).
- 다른 루트로 가는 관계의 `@editable` 과 `@behavior` 가, `ddd` 와 `hexagonal` 에서 그 관계를 보관하는 식별자에도 적용됩니다:
  `@editable` 이면 `PUT` 이 `buyerId` 를 바꾸고(전에는 거절했습니다), `@behavior` 면 생성을 포함한 어떤 요청도 넣지 못합니다.
- 관계에 붙인 `@jsonignore` 와 Jackson 어노테이션(`@dto:...JsonIgnore`, `JsonProperty(access = ...)`)이 `@writeonly`, `@readonly` 처럼 그
  관계의 키와 중첩된 행에도 적용됩니다. 이런 관계를 읽거나 키를 보내던 클라이언트는 이제 그럴 수 없습니다. 계속 필요하다면
  관계에서 그 표시를 빼십시오. JPA 를 쓰는 `layered` 에서는 `@updatable(false)` 를 붙인 관계가 `PUT` 으로 바뀌지 않으며(응답은 200, 행은 그대로), `@writeonly` 관계의
  키는 관계에 `@search` 를 붙였을 때만 검색 조건이 됩니다.
- 엔티티 자신의 `@encrypt` 필드를 `@search(words:...)` 에 넣으면 어노테이션 가이드에 적힌 대로 빌드가 멈춥니다. 그런 단어 검색은 아무것도
  찾지 못했습니다. 단어 목록에서 그 필드를 빼고, 필드 자신의 `@search(eq)` 로 찾습니다.
- `@encrypt` 필드를 이름으로 찾는 저장소 메서드(`existsByPhone`)는 DSL 경고이고, `-Pstrict` 빌드는 멈춥니다. 그런 메서드는 행을 찾은 적이
  없으니 쓰던 곳을 확인하세요: 중복 검사였다면 모두 통과시켰습니다. 검색(`@search(eq)`, `findBySearch`)을 씁니다.
- JPA: 테이블이 있는 엔티티를 상속한 엔티티가 Spring Boot 3.3 이상에서 시작됩니다: 그 클래스에 `@Table` 이 없습니다. 행은 전에도 지금도 부모의
  테이블에 있습니다. 직접 적은 `@table(...)` 은 쓰인 적이 없고 이제 DSL 경고가 나옵니다: 빼면 되고, 행은 그대로 있습니다.
- Ossie 내보내기: MyBatis 도메인의 시맨틱 모델이 코드 없는 enum 을 저장되는 대로 이름으로 적습니다. 전에는 숫자로 적었습니다.
- `@jpa:Enumerated(STRING)` 이 컴파일됩니다: 3.0 코드가 `EnumType` 을 import 합니다.
- JPA: 코드로 저장하는 enum 의 목록(`marks: List<Status>`, `@db(code)`)은 DDL 에서 코드 컬럼(`code VARCHAR(5)` 또는 `INTEGER`)이 됩니다. 전에는
  `TINYINT` 여서 `validate` 로는 시작되지 않았고, 저장은 실패했습니다. Kotlin 과 값 객체 안의 목록은 테이블이 아예
  없었습니다. 마이그레이션을 쓰면 다음 마이그레이션이 빠진 테이블을 만들고(직접 만든 테이블이 있으면 그 문장을 뺍니다), 타입 변경은 검토할
  주석으로 넣습니다: 주석 표시를 지우세요. 전에 코드가 없던 enum 이면 행에 순번이 들어 있으니, 그 값부터 바꿉니다.
- 키가 여러 컬럼인 엔티티를 가리키는 관계는 프로젝트 DDL 에서 그 컬럼 모두를 담은 외래 키 하나를 가집니다. 3.0 은 첫 컬럼에만 외래 키를 걸었고,
  받아 주는 DB 가 없어 스크립트가 실행되지 않았습니다. 다음 마이그레이션이 전체 키를 더합니다. 옛 키는 어느 DB 에도 없어 삭제문은 만들지 않습니다.
- 런타임을 직접 복사해 쓰는 프로젝트(`runtimePackages`): 3.1 소스에서 클래스를 다시 복사하세요. 생성 코드가 옛 복사본에 없는 메서드
  (`MappingContext.forValue`, `MaskedParts.keepEach`)를 부릅니다. 빌드는 클래스 목록만 보여 주고, 없는 메서드는 컴파일 오류로 나타납니다.
- 객체를 `@contentType` 없이 `multipart/form-data` 로 보내는 포트: 그 객체를 form 으로 보낼 때의 필드가 파트가 됩니다. `@jsonignore` 필드와 getter 가 없는
  필드는 더 이상 나가지 않고, 값 객체 안의 엔티티는 키와 일반 필드만 나갑니다. 파트 이름은 그대로입니다. 숫자, 날짜, enum 은 문자열로, 리스트는
  원소마다 파트 하나로, 안쪽 객체는 form 처럼 `@writeonly` 필드까지 담은 JSON 으로 나갑니다. 3.0 은 이를 XML(`<Long>12</Long>`)로 보냈고 날짜는 보내지
  못했습니다. 파라미터가 파일 자체이면(`file: FileSystemResource`) 파일을 보냅니다. 3.0 은 파일의 경로를 보냈습니다.
- 본문이 엔티티(`body: Store @body`)이거나 관계가 있는 검색 DTO 인 포트: 본문이 가리키는 행은 모든 content type 에서 키와 일반 필드만 나갑니다. 3.0 은 그
  행의 필드를 모두 보냈습니다. 멤버가 자신을 가진 엔티티를 다시 가리키거나 아직 읽지 않은 행이 있는 엔티티는 3.0 에서 보내지 못했고, 이제 나갑니다.
  상대 시스템이 이런 행에서 무엇을 읽는지 확인하세요. 더 보내려면 포트 전용 DTO 를 쓰세요. `httpPort: spring` 이면 빌드가 이런 포트를 포트 런타임에
  남기고 로그로 알립니다. 설정은 포트 가이드 2.3 을 따릅니다(`{domain}.{Port}.url` 은 양쪽에서 같습니다).
- GraphQL: `@view(read)` 필드가 입력 타입에서 빠졌습니다. 전에도 보낸 값은 저장되지 않았습니다. 이 필드를 쓰는 뮤테이션은 거절되므로 쿼리에서 빼세요.
  읽은 행을 그대로 다시 보내는 화면이라면 그 값에서도 빼야 합니다.
- DTO 가 값을 그대로 담는 곳(ddd, hexagonal, MongoDB)에서 값 객체 안의 참조(`home.clerk`)는 응답에 키와 일반 필드만 실립니다. 그 밖의 필드를 읽는
  화면이 있는지 확인하세요. 어떤 필드가 일반 필드인지, 더 실으려면 참조를 어디에 두는지는 어노테이션 가이드(`@embeddable`)에 있습니다.
- ddd 와 hexagonal 에서 값 객체 안의 참조가 없는 행을 가리키면 404(`reference.Store.home.clerk`)입니다. 3.0 은 행을 확인하지 않아 JPA 에서 409 나 500 이 났습니다.
  그 사이 삭제된 행을 가리키는 값도 수정할 때 거절됩니다. 엔티티 자신의 참조와 같습니다.
- `@joinBy` 로 쓰는 키(`card: Card @ManyToOne @joinBy(cardNo)` 의 `cardNo`)도 참조처럼 확인합니다. 없는 행을 가리키면 404(`reference.Loan.card`)이고, 전에는 저장되거나 409 였습니다.
  409 를 기다리는 클라이언트는 404 도 처리해야 합니다. 행에 이미 있는 키는 다시 보내도 됩니다.
- 값 객체 안의 참조 목록(`helpers: List<Clerk> @ManyToMany`, JPA): 다음 마이그레이션이 프로젝트 DDL 에 없던 조인 테이블을 만듭니다.
  Hibernate 가 이미 만든 테이블이라면 마이그레이션에서 그 문장을 빼세요.
- 목록이 있는 값 객체를 한 엔티티가 두 번 가질 때(`home`, `work`, JPA): 자리마다 테이블이 따로 생기고(`store_home_helpers`, `store_work_helpers`) 빌드도 알려
  줍니다. 프로젝트 DDL 에는 이 테이블이 없었습니다. Hibernate 가 둘이 같이 쓰는 테이블을 만들었다면 행을 옮기세요. 코드와 단순 값은 컬럼으로 구분됩니다:
  `INSERT INTO store_home_roles (store_store_id, home_roles) SELECT map_seq, home_roles FROM place_roles WHERE home_roles IS NOT NULL;`. 참조 목록
  (`store_helpers`)은 구분되지 않으므로 행을 양쪽에 복사한 뒤 맞지 않는 행을 지우거나, 목록을 다시 입력하세요.
- 두 엔티티가 상속한 `@abstract` 클래스나 두 엔티티가 가진 값 객체의 코드 목록: 엔티티마다 테이블이 생깁니다(`store_roles`, `desk_roles`). 전에는 테이블 하나
  (`frame_roles`)에 걸린 외래 키 두 개가 행을 거절했습니다. 다음 마이그레이션에 그 행을 복사하는 문장이 검토할 주석으로 들어갑니다.
- 두 번째 엔티티가 그 클래스를 상속하거나 값에 두 번째 자리가 생기면 그때부터 테이블 이름이 바뀝니다. 그 빌드의 마이그레이션이 테이블과 컬럼, 키의 이름을 바꾸고
  행은 원래 엔티티의 것으로 남습니다. 마이그레이션이 없으면 빌드가 바꿀 테이블을 한 번 알려 주니, 새 코드를 실행하기 전에 바꾸세요.
- 두 목록을 직접 같은 테이블에 둔 경우(`tags` 와 `sorted` 에 같은 이름의 `@jpa:JoinTable`): 전과 같이 빌드되고, 무엇을 쓸지 알려 주는 DSL 경고가 새로 나옵니다.
  - 컬럼까지 같으면(`joinColumns`, `inverseJoinColumns`) 한쪽을 바꿀 때 다른 쪽의 행이 지워지거나 다시 쓰입니다. 한쪽에 조건
    `@jpa:org.hibernate.annotations.SQLJoinTableRestriction("tag_id > 100")` 을 주거나(값의 목록은 `SQLRestriction`. 패키지 이름까지 써야 합니다) 테이블을 따로 주세요.
  - 컬럼이 서로 다르거나(`tags_tag_id`, `sorted_tag_id`. JPA 가 정하는 이름) 두 엔티티의 목록이면 어느 쪽에도 행을 저장할 수 없습니다. 생성된 DDL 에서 두 컬럼이 모두
    `NOT NULL` 이기 때문이고, 전에도 그랬습니다. 한쪽에 테이블을 따로 주세요. 직접 만든 테이블이고 컬럼이 `NULL` 을 받으면 전처럼 동작합니다.
- 이름을 정하지 않았는데 두 목록의 테이블 이름이 같아지는 경우(`Store` 의 `homeItems` 와 `StoreHome` 의 `items`, 둘 다 `store_home_items`): 빌드가 멈춥니다.
  이런 테이블에는 행을 저장할 수 없었습니다. 메시지가 알려 주는 목록에 `@jpa:JoinTable(name="home_items")` 처럼 이름을 주세요. 다음 마이그레이션이 그 테이블을 만들고,
  전 테이블의 `DROP COLUMN` 두 개를 검토할 주석으로 남깁니다. 주석을 풀어 실행하세요. 두 컬럼이 `NOT NULL` 이라, 지우기 전에는 남은 목록에도 행이 들어가지 않습니다.
  두 목록이 코드 목록(`homeRoles` 와 `roles`)이면 `@jpa:CollectionTable(name="home_roles")` 를 적습니다. Hibernate 가 만든 테이블에서는 두 목록이 서로의 행을 덮어썼습니다.
  전 테이블에 남은 행이 맞는지 확인하고, 이름을 준 목록의 코드는 다시 입력하세요. 새 테이블은 비어 있습니다.
- Kotlin: 목록의 테이블에 패키지까지 적어 준 컬럼(`joinColumns=[jakarta.persistence.JoinColumn(name="store_id")]`)이 프로젝트 DDL 에 들어갑니다. 전에는 JPA 의 이름(`store_store_id`)이 들어갔습니다.
  다음 마이그레이션이 이 컬럼을 추가하고, 전 컬럼 두 개의 `DROP COLUMN` 을 검토할 주석으로 남깁니다. 주석을 풀어 실행하세요. 전 컬럼이 `NOT NULL` 이라, 지우기 전에는 행이 들어가지 않습니다.
  테이블을 이미 직접 고쳤다면 이 문장들을 빼세요.
- 다른 엔티티가 `TABLE_PER_CLASS` 로 상속하는 엔티티: 다음 마이그레이션이 이 엔티티의 목록에 걸린 외래 키와 이 엔티티를 가리키는 외래 키를 삭제합니다.
  이 키는 상위 엔티티의 테이블만 가리켜서, 하위 엔티티의 목록과 참조를 거절했습니다.
- DTO 가 그대로 담는 값 객체(ddd, hexagonal, MyBatis, MongoDB)의 `@writeonly`, `@nooutput`, `@jsonignore`, `@readonly`, `@noinput` 부분은 수정해도
  남습니다. 3.0 은 읽은 행을 다시 보내면 그 부분을 비웠습니다. 비우려면 서비스에서 직접 비우세요.
- `schema.yml` 에 담은 값의 접두어가 나옵니다: `home: Site @Embedded(prefix = "home")`.
- 엔티티나 값 객체의 값 목록(`tags: List<String>`, JPA)을 매퍼가 옮깁니다. 3.0 은 필드만 만들고 요청이 보낸 값을 저장하지 않았습니다.
  `List<string>` 도 컴파일됩니다. 값 객체의 목록(`spots: List<Pin> @dtype(List<PinDTO>)`)도 2.x 처럼 요청이 씁니다. 다음 마이그레이션이 그 테이블을
  추가합니다.
- 검색 요청이 쓰는 이름(`pageSize`, `sortCode` 등)과 같은 이름의 엔티티 필드는 그 이름으로 검색하지 않고 경고를 냅니다. 3.0 은 컴파일되지
  않는 검색 DTO 를 만들었습니다.
- MyBatis·MongoDB: `@expose` 가 끌어낸 검색 조건 중 그 모드가 적용할 수 없는 것은 경고 없이 빠집니다. 생성 파일은
  같습니다(#408).
- MongoDB: 빌드를 멈추던 반대편 일대일(`card: Card @OneToOne(mappedBy="holder")`)이 있는 모델이 이제 빌드됩니다.
  반대편의 id(`cardCardId`)를 보내는 검색은 400 으로 거절됩니다(#422).
- 계약 테스트(`testCode: contract`): 레이어드 생명주기 전이에 `@access` 케이스가 생깁니다(#409). 새 행과 함께 보내는 멤버는
  자기가 참조하는 엔티티마다 만든 행을 싣고, 다른 엔티티를 위해 만든 행은 그 엔티티의 `@invariant` 를 통과합니다
  (#422). 그렇게 만든 행을 애플리케이션이 거절하면, 지원 클래스의 `new<Entity>Row()` 가 행을 만드는 법을 정합니다.
- `@Mask` 옵션(`DIGITS(head, tail)`, `PARTS`, `ALL`, `using`, `scope = MaskScope.LIST`, #355·#392)은 새것이고
  선택입니다: `@Mask(MaskType.X)` 만 쓰는 프로젝트는 같은 파일을 생성하고 같은 JSON 을 답합니다. 개발자의 것으로 둔
  계약 테스트 지원 클래스에는 `LIST` 필드용 `assertExportedMasked` 가 없으니 `build/elasticore/contract/` 에서
  가져와 더합니다. 그 전까지 실행은 그 엔티티의 내보내기 테스트를 빼고 그렇게 알립니다.
- gRPC 클라이언트(#508): 3.0 코드의 모든 `<Service>Client`(Java·Kotlin)에 `grpc.<service>.deadline-ms` 에서 읽는
  `deadlineMs` 와, 모든 호출이 거치는 private `stub()` 이 생깁니다. 기본값 `0` 은 데드라인을 두지 않으니 클라이언트는
  전과 같이 동작합니다. 속성을 정하면 서버가 제때 답하지 않은 호출은 `DEADLINE_EXCEEDED` 인 `StatusRuntimeException` 을
  던집니다(포트 가이드 "4. gRPC Port"). 2.x 호환 클라이언트는 바뀌지 않습니다.
- `@url` 없는 HTTP 포트(#516): 포트 런타임에서 그 인터페이스(Java·Kotlin)에
  `@ExternalService(protocol="http", id="shop.NoUrlPort" ,url="")` 가 붙고, 모델의 `@auth`·`@timeout` 값도 함께 실립니다. 3.0 은
  어노테이션을 쓰지 않아 그 포트의 빈이 없었습니다. 이제 런타임이 빈을 등록하고, 그 빈은 `{domain}.{Port}.url` 을 호출합니다. 주소 없는
  호출은 `shop.NoUrlPort.url is not set` 으로 실패합니다(포트 가이드 2.3). 그런 포트에 직접 만든 빈이 있으면 그 빈이 그대로 주입됩니다:
  등록된 빈은 그 옆에서 빠지고, 직접 만든 빈이 `@Primary` 이면 포트 이름으로 남습니다. `@ConditionalOnMissingBean` 으로 선언한
  빈은 포트 런타임의 등록이 먼저 로드되는 곳에서는 건너뛰어집니다. `@url` 이 있는 포트도 그렇습니다.
  Spring 클라이언트로 생성되는 포트(`httpPort: spring`)와 2.x 호환 출력은 바뀌지 않습니다.

---

## 요약: 고칠 것이 없습니다

라이브러리 버전만 올리면 됩니다. `env.yml` 도 `build.gradle` 도 모델 파일도
그대로 두십시오.

```gradle
- implementation      'io.elasticore:elasticore-base:2.2.260703'
+ implementation      'io.elasticore:elasticore-base:3.0.261207'
```

**생성되는 소스 코드는 바뀌지 않습니다** - 2.x 의 결함을 고친 몇 곳만 다르고, 그 목록은
`elasticore-history.md` 에 있습니다. 3.1 부터는 두 가지가 더 다릅니다: 검색 DTO 가 엔티티의 순서에 좌우되지 않고(`@searchable(entity=X)` DTO 에서 적지 않은 X 의 필드가 빠짐. 2.2.261026 도 같음),
`@dtype` 이 붙은 임베디드 값이 OpenAPI 문서에서 읽기 전용이 아닙니다. 2.x 처럼 손으로 쓴 `elcore` 태스크나 `@ElastiCore` 로
생성하는 프로젝트는 2.x 생성기를 그대로 부르므로, 3.0 의 새 기능(DDD, 헥사고날, Kotlin,
TypeScript)은 선언해야 켜집니다.

이 약속은 2.2(2.2.260703 이후)에서 올릴 때의 것입니다. 2.0.x·2.1.x 에서 올리면, 그 뒤의 어느 생성기로든 -
3.0 의 `output = 'v2'`, 손으로 쓴 태스크, 2.2 의 마지막 판 - 첫 빌드가 아래 "2.0·2.1 에서 올릴 때" 의 파일들을 한 번
다시 씁니다: 2.2 가 바꾼 것들로, `elasticore-history.md` 가 아니라 2.2 의 이력에 적혀 있습니다. 3.0 이 그 목록에 더하는 것은
없으므로, 그 첫 빌드의 diff 는 그 목록이 전부입니다.

### Gradle 플러그인(`id 'io.elasticore'`)으로 옮긴다면: `output = 'v2'`

3.0.261028-rc3 부터 플러그인은 **아무것도 선언하지 않으면 3.0 코드**(레이어드 Java 의 v3 번들)를
생성합니다. 2.x 코드를 그대로 유지하려면 한 줄을 적습니다:

```gradle
elasticore {
    output = 'v2'      // 2.x 생성기가 쓰던 코드 그대로. 빌드가 2.x 생성기(elcore)를 부릅니다
}
```

적지 않고 빌드하면, 생성기가 2.x 가 만든 소스(첫 줄 `//ecd:..._V2.x`)나 2.x 호환으로 돌았던 마지막 실행의 기록
(`build/elasticore/server.mode`)을 찾아 **아무 소스도 쓰지 않고 멈춥니다** - 버전만 올렸는데 소스 수백 개가 다시 쓰이고 검색·거절 응답·접근 검사의 동작이 바뀌는
일을 막기 위해서입니다. 메시지대로 `output = 'v2'`(유지) 나 `output = 'v3'`(3.0 코드로 이동) 중 하나를
적으면 됩니다. 한 번만 실행할 때는 `-Pv2` / `-Pv3` 도 됩니다. 도메인의 `env.yml` 이
`publisher.rules: [jpa-springboot]` 를 적고 있으면(3.0.261028-rc3 전의 초기화 마법사가 레이어드 Java 에
적던 값) 그 프로젝트도 2.x 코드를 유지합니다.

3.0 코드로 옮기면 달라지는 동작은 아래 "3.0 기능을 쓰고 싶다면" 과 `elasticore-history.md` 에 있고, 손볼 코드는
그 안의 "2.x 코드에서 옮길 때 손볼 것" 에 있습니다.

`output = 'v3'` 로 옮기는 첫 빌드는 2.x 가 생성해 **손으로 고친** 파일도 3.0 코드에 병합합니다: 그 파일들의 2.x 원본을
메모리에서 다시 만들어(`[elcore3] upgrade : ...`) 첫 줄 `//ecd:` 의 해시와 같은 것을 기준으로 고친 내용을 남깁니다.
고치지 않은 파일은 3.0 코드로 새로 쓰이고, 기준을 확인할 수 없는 파일은 전처럼 건너뛰고 알립니다. 이 첫 빌드는 모든
도메인을 한 번에 합니다(`-Pdomain` 이면 아무것도 쓰지 않고 멈춥니다) - 이 빌드에서 생긴
`.elasticore/generated-base.zip` 를 생성 파일과 함께 커밋하세요(`elasticore-env-guide.md` 9-2). 한 번만 생성하는 파일(확장 서비스·
컨트롤러)은 개발자의 것이라, 3.0 의 변경이 고친 줄과 겹치면 충돌 표시 없이 그대로 두고 손으로 옮길 것을 경고합니다.
3.0 이 더 만들지 않는 생성 파일은 지워지지만, 남는 소스가 아직 쓰는 것은 남기고 어느 파일이 쓰는지 알립니다
(`... is no longer generated, but ... still uses it - kept`) - 아래 표의 "서비스·리포지토리" 를 보십시오.
애플리케이션 클래스에 `@ElastiCore` 를 붙여 생성하던 프로젝트는 옮길 때 그것을 지웁니다(`annotationProcessor` 의
elasticore-base 도) - 컴파일할 때마다 2.x 생성기를 돌리기 때문입니다. 3.0 코드 위에는 쓰지 않고 그 까닭을 알리며 컴파일이 실패합니다(3.0.261221 까지는
2.x 코드를 다시 썼고, 병합은 그것을 개발자의 편집으로 받았습니다). 손으로 쓴 `elcore` 태스크도 똑같이 거절됩니다: 플러그인의 것을 쓰십시오.
레이어드 Java 의 v3 번들(`jpa-springboot-v3`)은 2.x 번들에 없는 규칙을 더 씁니다 - `@access`·`@owner` 접근 검사
(`jpa-service-access`), 오류 코드가 있는 거절 응답(`spring-api-errors`), 서버가 정하는 필드의 쓰기 보호
(`jpa-write-guard`). 검색에서는 `like` 가 대소문자를 무시하고 `gt`·`gte` 같은 키워드가 기호와 같아집니다. `@fetchjoin` 연관은 2.x 처럼 페이지
검색에서 루트와 함께 가져옵니다(3.0.261029-rc4 부터 - 그 전의 v3 서비스는 가져오지 않았습니다).

### 근거

3.0 개발 기간 전체에 대해 샘플 프로젝트의 생성 소스를 비교했습니다:

```
2.2.260703 → 3.0.260829   생성 도메인 소스 변화: 0개
```

수정된 파일이 몇 개 보이지만 전부 `_V2.2` 스탬프로, 3.0 이전에 샘플 모델에
엔티티를 추가하면서 생긴 것입니다. 또한 현재 코드로 재생성해도 커밋된
트리와 차이가 없습니다.

### 2.0·2.1 에서 올릴 때

2.2 판이 아래 출력을 바꿨습니다. 3.0 의 `output = 'v2'` 는 2.2 의 마지막 판이 쓰는 것을 쓰므로, 2.0.x·2.1.x 로 생성한
프로젝트는 3.0 의 첫 빌드에서 이 변경을 한 번 봅니다. 내용이 바뀐 파일만 다시 쓰이고, 다른 파일은 한 바이트도
바뀌지 않습니다.

| 무엇이 | 2.0·2.1 출력 | 2.2 와 3.0 (`output = 'v2'`) | 부터 | 할 일 |
|---|---|---|---|---|
| 사용자 메서드가 없는 리포지토리 | `import <dto>.*;` 와 `import <enums>.*;` | import 하지 않음 | 2.2.260415 | 리포지토리의 보호 블록 안 코드가 DTO 나 enum 을 쓰면 그 블록에서 import 합니다 |
| `XxxRepositoryHelper` | `import <dto>.*;` | import 하지 않음 | 2.2.260415 | 위와 같음 |
| `@extend` 의 부모가 다른 도메인에 있는 엔티티 | `extends com.x.common.entity.Parent` | `import com.x.common.entity.Parent;` 와 `extends Parent` | 2.2.260415 | 없음 |
| DTO 에 자동으로 더해지는 중첩 관계 필드(`customerCustomerId` 옆의 `CustomerDTO customer`) | `@Schema(description = "...")` | `accessMode = Schema.AccessMode.READ_ONLY` 가 더해짐 | 2.2.260703 | 없음: OpenAPI 문서만 바뀌고 JSON 은 그대로입니다 |
| DSL 검사: 필드보다 긴 enum 값, 애노테이션 뒤의 `!`(`@onetomany!`), 기본 타입에 붙은 관계 애노테이션, 없는 타입이나 `@fk` 대상 | 검사하지 않음 | `DSL_WARN`, 그리고 `elcore` - 따라서 플러그인 빌드 - 가 **실패** | 2.2.260415 | 메시지가 가리키는 모델 줄을 고칩니다 |
| 첫 줄 `//ecd:..._V1.0` | `_V1.0` (2026-03-01 전에 빌드된 모든 생성기) | `_V<major.minor>`, 내용이 바뀐 파일에만 씀 | - | 없음: `_V1.0` 이 남은 파일은 바뀌지 않은 것입니다 |

---

## 그래도 달라지는 것 (전부 버그 수정)

### 1. `schema.yml` 의 위치와 인코딩

| | 2.x | 3.0 |
|---|---|---|
| 위치 | 저장소 루트 (모듈 것은 갱신 안 됨) | 자기 blueprint 옆 |
| 인코딩 | 플랫폼 기본값 (한글 Windows = MS949) | UTF-8 |

**할 일**: 저장소 루트에 있던 옛 `schema.yml` 은 더 이상 갱신되지 않으므로
삭제하십시오. 한글 라벨이 깨져 있었다면 이제 정상입니다.

### 2. 생성 코드가 모델을 가진 모듈에 놓입니다

일부 구성에서 생성 코드가 저장소 루트로 새어 나가던 문제가 고쳐졌습니다.

**할 일**: 저장소 루트에 정체를 알 수 없는 생성 파일 묶음이 있다면 그것이
이 문제입니다. 삭제하십시오. 정상 위치에 다시 생성됩니다.

### 3. `DTOUtils.getMetaInfo(Class)` → `getMetaInfo(Class<T>)`

IDE 가 생성된 컨트롤러의 호출부에 raw type 경고를 표시하던 문제입니다.

**할 일**: 없습니다. 시그니처 서술자
(`(Ljava/lang/Class;)Ljava/util/Map;`)가 동일하여 재컴파일 없이 기존
바이너리가 그대로 동작합니다.

### 4. 3.0 이 더한 DSL 검증은 2.2 모델에 반응하지 않습니다

**3.0 이 추가한** `DSL_WARN` 은 `@root`, `commands:` 같은 DDD 번들의 문법에만
적용되므로, 2.2 에서 통과하던 모델은 3.0 에서도 통과하고 `-Pmode=valid` CI 가 갑자기
실패하지 않습니다. 2.0·2.1 모델에는 2.2.260415 가 더한 검사가 처음 적용되고, 하나라도 걸리면 `elcore` 가 실패합니다(위 "2.0·2.1 에서 올릴 때"). 3.0 코드(`elcore3`)로 옮기면, 필드보다 긴 enum 값은 3.0.261119 다음 판부터 거기서도 빌드를 멈춥니다(그 전에는 경고).

### 5. `supportAI` 가 제거되었습니다

`supportAI: true` 도메인은 Spring AI 도구 없이 서비스가 생성되고, 생성할 때 경고가 출력됩니다.
**할 일**: `env.yml` 에서 이 줄을 빼고, 2.x 가 생성한 `XxxService` 에 남은 `@Tool` 메서드를 지우세요
(`elasticore-env-guide.md` 3장).

---

## 3.0 기능을 쓰고 싶다면 (선택)

여기서부터는 **원할 때만** 하십시오. 손으로 쓴 2.x 태스크나 `output = 'v2'` 로는 계속 2.x 동작입니다.

### 무엇이 생기나

| 번들 | 내용 |
|---|---|
| `jpa-springboot` | 2.x 와 같은 코드 (`output = 'v2'` 와 같음) |
| `jpa-springboot-v3` | 레이어드 Java 의 3.0 코드 - 플러그인의 기본값 (3.0.261028-rc3 부터) |
| `ddd-springboot` | 집합체 경계, 불변식, 도메인 이벤트, 값 객체 |
| `hexagonal-springboot` | 위 + 인바운드 포트, 헥사고날 패키지 배치 |
| `*-kt` | 위 셋의 Kotlin 판 |
| `ts-model` | 브라우저용 DTO, enum, 타입 있는 REST 클라이언트 |

### 켜는 법

도메인의 `env.yml`:

```yaml
elasticore:
  config:
    publisher:
      rules: [ddd-springboot]
```

**주의: 이 설정은 규칙엔진이 읽습니다.** 규칙엔진은 `@ElastiCore` 애노테이션
프로세서와 별개의 진입점이고, 일반 빌드는 이 설정을 보지 않습니다. 실행
방법은 `elasticore-rule-guide.md` 의 "내 프로젝트에서 규칙엔진 실행하기" 를
보십시오.

**검색의 `like` 가 대소문자를 무시합니다.** v3 번들(2.x 코드를 유지하는 레이어드 Java 제외 - 플러그인의 기본값,
헥사고날·DDD, `-Pv3`, 모든 Kotlin 빌드)에서 문자열 필드의 `@search(like)` 는 `%__%` 처럼 대소문자를 무시하는 포함 검색입니다. 2.x 처럼
구분하려면 `@search(%_%)` 로 바꿉니다. 비교는 `lower(컬럼)` 으로 하므로, 포함 검색을 `pg_trgm` 같은 인덱스로
받치고 있었다면 그 인덱스를 `lower(컬럼)` 에 다시 만드십시오.

**`@fetchjoin`·`table.autoJoin` 은 v3 번들에서도 2.x 처럼 동작합니다(3.0.261029-rc4 부터).** CoreService 에
`withJoinFetches()` 가 생성되고, 페이지 검색(`findBySearch`)이 그 연관을 루트와 함께 가져옵니다(LEFT JOIN FETCH, count
쿼리 제외). 확장 서비스에서 `withJoinFetches()` 를 부르는 코드도 컴파일됩니다. v3 에서는 그 연관이 있는 엔티티에만
생성되고(2.x 는 모든 CoreService 에 - 아래 표), 페이지 검색 밖(`findAll`, `listBySearch`)에는 적용되지 않습니다.
3.0.261028-rc3 까지의 v3 서비스는 가져오지 않아 연관을 행마다 따로 읽었고(N+1), 생성할 때 경고만 냈습니다.

### 2.x 가 생성한 프로젝트를 3.0 코드로 옮기는 순서

2.x 코드는 2.x 가 쓴 것일 수도, 3.x 릴리스가 `output = 'v2'` 로 쓴 것일 수도 있습니다. 3.1.0-rc5 까지는 뒤의 경우를 알아보지 못해서, 직접
고친 파일이 `//ecd:` 줄과 함께 2.x 코드로 남았습니다. 그런 파일은 지우고 빌드한 뒤 고친 내용을 다시 넣습니다.

1. **지금 그대로 빌드.** `elasticore { output = 'v2' }`(또는 2.x 태스크)를 유지하고 `./gradlew build`: 출발점이
   컴파일되고 테스트가 통과합니다. 커밋해 둡니다 - 아래 단계는 이 상태와 비교합니다.
2. **옮기기 전에 점검** (3.0.261113-rc13 부터): `./gradlew elcoreMigrationCheck` 는 첫 3.0 빌드를 아무것도 쓰지 않고
   돌립니다 - 소스도, 삭제도, `.elasticore/generated-base.zip` 도 없이 - 그리고 `build/elasticore/migration-check.md` 를 씁니다:
   - 빌드가 지우거나 더 이상 쓰지 않을 생성 파일 중 직접 쓴 코드가 쓰는 것 (리포지토리의 `helper.getXxx()`
     포함) - 그 엔티티에 먼저 `@repository`(또는 `@service`·`@expose`)를 적습니다;
   - 고친 파일 중 충돌할 것, 그대로 둘 것, 2.x 코드로 남을 것(base 확인 안 됨);
   - 더 써 넣은 파일에서 병합이 빼 버릴 import;
   - "Also" 절에: 새 `<Domain>ApiErrors` 가 먼저 답하게 될, 직접 쓴 `@RestControllerAdvice`,
     DTO 의 `@readonly`·`@noinput` 필드에 값을 넣는 직접 쓴 줄, 그리고 `List` 에서 `Page` 로 바뀌는 `findBySearch` 를
     부르는 직접 쓴 줄(모두 아래 표).
   모델 검사가 모델을 거절하거나 파일을 생성하지 못하면 점검은 빌드가 멈출 곳에서 멈춥니다: 보고서 맨 위
   ("The check did not finish")에 이유가 있고, 태스크는 첫 이유를 말하며 실패합니다.
   DSL 을 고치고, 첫 절에 남는 것이 없을 때까지 점검을 다시 돌립니다.
3. **옮기기.** `elasticore { output = 'v3' }` 와 `./gradlew compileJava`. 출력되는 상태는 점검이 출력한 것과
   같습니다. `CONFLICT` 를 하나씩 풀고, `KEPT` 줄이 말하는 것을 옮긴 뒤, 아래 표대로 고칩니다.
4. **테스트.** 테스트를 돌리고 API 를 불러 봅니다: 동작이 달라지는 것은 표에 있습니다(저장 전 검증, 행 단위
   삭제, 대소문자를 무시하는 `like`). `.elasticore/generated-base.zip` 를 소스와 함께 커밋합니다 - 다음 빌드가 그것과 병합합니다.

### 2.x 코드에서 옮길 때 손볼 것

2.x 가 생성한 코드(또는 `output = 'v2'`)를 쓰던 프로젝트가 v3 번들로 옮기면, 아래 차이가 컴파일이나 테스트에서
드러납니다. 도메인 9개짜리 프로젝트를 옮기며 실제로 걸린 것들입니다.

| 무엇이 | 2.x 코드 | v3 코드 | 할 일 |
|---|---|---|---|
| 서비스·리포지토리가 생기는 엔티티 | 키가 있으면 `XxxRepository`, `@template`·`@searchable` DTO 가 있으면 `XxxCoreService`·`XxxService`·컨트롤러까지 (`@service`·`@expose` 없이도) | `@expose`(컨트롤러까지), `@service`(컨트롤러 없이), `@repository`(리포지토리와 `helper.getXxx()` 만, 3.0.261113-rc13 부터) 를 적은 엔티티만 | 그 엔티티의 줄에 `@expose` 를 적습니다(2.x 처럼 컨트롤러까지 - 고치지 않은 컨트롤러는 3.0 것으로 바뀝니다). 직접 쓴 코드가 `helper.getXxx()` 로만 읽고 쓰는 엔티티는 `@repository` - 서비스·API 없음. 아무것도 적지 않으면 그 엔티티의 2.x 서비스·리포지토리는 쓰는 곳이 없어질 때 지워집니다 |
| `@expose` 도 `@service` 도 없는 엔티티의 CoreService `findBySearch(searchDTO)` 와 `POST .../search` | `List` 와 JSON 배열 - 찾은 행 전부 (`@pageable` 이 있거나 검색 DTO 에 `pageSize` 가 있을 때만 `Page`). `@expose` 나 `@service` 가 있으면 2.x 도 `Page` | 엔티티에 `@expose` 나 `@service` 를 적고 나면(윗줄) `Page`, 응답은 행이 `content` 에 든 페이지 객체 | 행이 전부 필요한 곳은 `List` 를 돌려주는 `listBySearch(searchDTO)` 를 부릅니다. `findBySearch(...)` 의 반복문이나 `.stream()` 은 그대로 컴파일되면서 첫 페이지만 봅니다. 배열을 읽는 클라이언트가 있으면 컨트롤러의 `search` 가 서비스의 `listBySearch(searchDTO)` 를 돌려주게 합니다(`hexagonal` 에서는 컨트롤러가 쓰는 유스케이스에 이 메서드가 없으므로 서비스를 주입합니다). 부르는 줄과 해당 컨트롤러는 `elcoreMigrationCheck` 가 알려 줍니다(3.1.0 부터, 엔티티에 표시를 적은 뒤) |
| env.yml 에 `table.prefix: el_` 이 있고 `@table(note)` 를 쓴 엔티티 | `@table` 이름 앞에 접두어: `el_note` (`@table(el_def)` 는 `el_el_def`) | 3.0.261116-rc16 부터 같음. 3.0.261115-rc15 까지의 v3 는 `@table` 이름만 썼음(`note`): 실행 중 `relation "note" does not exist` | 할 일 없음. 그 버전 때문에 `@table` 을 접두어까지 넣어 고쳤다면(`@table(el_note)`) 되돌립니다(`@table(note)`). 접두어로 시작하는 `@table` 과 그 테이블 이름(`el_el_...`, 2.x DB 라면 맞는 이름)은 `elcoreMigrationCheck` 가 알려 주고, 빌드는 경고하지 않습니다 |
| enum 필드의 `@column` (`@col`·`@db`) | 읽지 않음: 컬럼은 필드 이름 `role` | 3.1.0 부터 적은 이름의 컬럼 `role_cd` | 3.0 코드를 실행하기 전에 컬럼 이름을 바꾸거나 그 표기를 뺍니다(위의 "enum 필드의 @column"). `elcoreMigrationCheck` 가 "Also" 절에 나열합니다 |
| `clob`·`blob`, 또는 손으로 넣은 `@Lob` | `clob` 은 매핑되지 않음(`text` 를 씀) | 3.0.261116-rc16 부터 행 안의 긴 문자열·바이트(PostgreSQL text·bytea). 3.0.261115-rc15 까지는 `@Lob`: PostgreSQL 은 값을 따로 두고 컬럼에 번호(oid)만 남기며, `ddl-auto: validate` 는 `text` 컬럼을 거절 | PostgreSQL 에서 `String` 에 손으로 넣은 `@Lob` 은 지우고, 그동안 쓰인 행은 text 컬럼으로 옮깁니다(`lo_get(oid)`) |
| 키를 받는 엔티티 생성자 | `new Order(id)` | 없음 (기본 생성자만) | 연관에 넣을 참조는 `repository.getReferenceById(id)`, 테스트 데이터는 기본 생성자와 setter 로 만듭니다 |
| 키가 있는 `@abstract` 엔티티 | 추상 `@Entity` (키가 없을 때만 `@MappedSuperclass`). 서비스가 있으면 매퍼의 `new X()` 가 컴파일되지 않음 | `@MappedSuperclass`: 테이블이 없고, 그 리포지토리는 시작되지 않음 ("Not a managed type") | 다형성으로 읽는 루트라면 `@abstract(entity)` 로 적으세요. `@jpa:Inheritance` 가 유지되고 생성은 없습니다 |
| 직접 더 써 넣은(병합되는) 파일의 코드가 2.x 와일드카드 import(`import ...dto.*;`)로 클래스를 쓰는 경우 | 와일드카드 | 생성 코드가 클래스를 하나씩 import | 3.0.261113-rc13 부터는 할 일 없음: 남겨 둔 2.x 와일드카드는 생성 코드가 그 패키지에서 import 하는 동안 병합이 남깁니다. 그 전에는 지워져 코드가 컴파일되지 않았습니다(`cannot find symbol`) - 그 import 를 직접 넣습니다. 남은 와일드카드 둘이 같은 이름의 클래스를 가지면 모호해지니 그 클래스를 이름으로 import 합니다 |
| 보호 블록(`// !----` ~ `// ----!`) 안 코드가 쓰는 import | `jakarta.persistence.*`·`java.util.*` 같은 `*` import 덕에 컴파일됨 | 생성 코드가 쓰는 것만 import | 블록이 쓰는 import 를 `package` 아래의 보호 블록에 적습니다 (`elasticore-dev-guide.md` 의 "사용자 코드 보존 블록"). 3.0.261114-rc14 부터 `elcoreMigrationCheck` 가 블록에 필요할 수 있는 import 를 보고서("Imports the build would take out of your files")에 적고 `elcore3` 가 경고합니다 |
| `@fetchjoin`·`table.autoJoin` | `withJoinFetches()` 로 페이지 검색에서 루트와 함께 가져옴 | 같음 - 3.0.261029-rc4 부터 (3.0.261028-rc3 까지의 v3 는 가져오지 않았음, 위) | 없음. rc3 까지의 v3 로 옮기며 `JoinSpec.fetchJoin()` 으로 대신 쓴 쿼리는 그대로 동작합니다 |
| CoreService 의 `withJoinFetches()` | 모든 CoreService 에 - 가져올 연관이 없으면 아무 조건도 더하지 않는 빈 Specification | 가져올 연관(`@fetchjoin`·`table.autoJoin`)이 있는 엔티티에만 | 연관이 없는 엔티티의 확장 서비스가 부르면 컴파일되지 않습니다. 2.x 에서도 아무것도 하지 않던 호출이므로 `.and(withJoinFetches())` 를 지웁니다 |
| `@writeonly`·`@nooutput` 값 | 엔티티 → DTO 로 복사 (JSON 응답에서만 빠짐) | 복사하지 않음 | 서버 코드에서 그 값이 필요하면 엔티티에서 읽습니다 |
| 직접 쓴 코드가 `save`·`update` 전에 DTO 에 넣는 `@readonly`·`@noinput` 값 | DTO → 엔티티로 복사되어 저장됨 | 복사하지 않음: 서버가 정하는 값이라 DTO 에 넣은 값은 오류 없이 버려짐 | 확장 서비스의 `beforeSave(entity, request)` 에서 엔티티에 넣습니다(아래). DTO 에 그런 setter 를 부르는 직접 쓴 줄은 `elcoreMigrationCheck` 가 알려 줍니다 |
| 엔티티의 DTO 필드에 적은 `@default` | DTO 가 기본값으로 시작함: `new OrderDTO().getQty()` 는 기본값이고, 그 필드를 보내지 않은 수정은 저장된 값을 기본값으로 되돌림 | DTO 는 빈 채로 시작함: 생성은 기본값을 저장하고, 수정은 저장된 값을 그대로 둠 | 직접 쓴 코드가 새 DTO 에서 기본값을 읽는다면 엔티티에서 읽습니다 (`elasticore-annotation-guide.md` 의 "@default") |
| 양 끝을 준 `date` 검색 (`@search(between)`, 그리고 `@expose` 의 모든 `date`) | `To` 다음 날의 행도 답함 | `From` 부터 `To` 까지의 날을 답함 | 호출하는 쪽이 이를 피하려고 `To` 를 하루 앞당겨 보낸다면 그 처리를 뺍니다 |
| 1:1 관계의 반대쪽 (양쪽 모두 `customer: Customer @OneToOne`, 또는 `@OneToOne(mappedBy=...)`) | 양쪽에 컬럼이 있고 둘 다 씀 | `mappedBy` 를 적으면 그쪽에는 컬럼이 없고, 상대 행으로 읽음 | 반대쪽 컬럼에만 저장된 짝은 더 이상 찾지 못합니다: 3.0 코드를 실행하기 전에 키를 가진 쪽으로 옮기고, 옛 컬럼의 `NOT NULL` 을 풉니다. 관계와 SQL 은 `elcoreMigrationCheck` 가 나열합니다 |
| 검색의 `pageSize` | 상한 없음 | 1000 을 넘으면 400 | 더 많이 읽는 화면이나 내보내기가 있으면 `@expose(maxPageSize=N)` 이나 `config: maxPageSize` |
| 아무 속성으로나 정렬 | 정렬됨 | 응답에 없는 속성이면 400 | 응답에 있는 속성으로 정렬합니다 |
| `@expose` 에서 `@writeonly`·`@nooutput`·`@password` 필드로 검색 | 검색 DTO 의 속성 | 그 속성이 없음: 보내면 오류 없이 더 많은 행을 찾음 | 클라이언트에서 뺍니다. 필요한 조건이면 직접 적은 검색 DTO 에 `@search` 필드로 둡니다 |
| CoreService `save(dto)` | 키가 이미 있으면 그 행을 덮어씀 | 먼저 Bean Validation (`ConstraintViolationException`), 키가 이미 있으면 `DuplicateKeyException` | 있는 행은 `update(dto)` 로 바꿉니다 |
| CoreService `update(dto)` | 검증 없음 | 먼저 Bean Validation (기본은 보낸 값만) - 없는 키보다 검증 오류가 먼저 납니다 | |
| CoreService `delete(searchDTO)` | 조건으로 한 번에 지움 (bulk DELETE) | 찾은 행을 하나씩 지움 - 엔티티 리스너와 cascade 가 동작합니다 | |
| CoreService `updateBySpecification` | 한 번의 bulk UPDATE | 행마다 읽어 매퍼로 바꾸고 저장 - 버전·감사 필드·`beforeSave` 가 적용됩니다; 조건이 하나도 없는 검색 DTO 는 거절합니다(3.1.0) | |
| `@Order` 없이 직접 쓴 `@RestControllerAdvice`·`@ControllerAdvice` (오류 봉투, 모든 예외 처리) | 모든 컨트롤러에 답함 - 2.x 는 advice 를 쓰지 않음 | 엔티티를 노출하는 도메인마다 컨트롤러 옆(`control`, 없으면 `service`)에 `<Domain>ApiErrors` 가 `@Order(Ordered.LOWEST_PRECEDENCE - 1)` 로 생김: 그 패키지와 그 아래의 컨트롤러에는, 직접 쓴 것까지, 이것이 먼저 답함 - 직접 정한 상태·본문 대신 404·409·400 problem 본문 | 지금 답을 지키려면 그 advice 에 `@Order(Ordered.LOWEST_PRECEDENCE - 2)` 를 붙이거나, `suppress: [spring-api-errors]` 로 그 파일을 끕니다(`elasticore-ddd-customize-guide.md`). 그러면 먼저 답하는 `@ExceptionHandler(Exception.class)` 가 `BadRequestException`(범위를 벗어난 페이지·정렬)도 받는데, 이것은 받는 처리기가 없을 때만 400 입니다: 400 으로 답하는 처리기를 둡니다. 그런 advice 는 `elcoreMigrationCheck` 가 하나씩 알려 줍니다 |

`save(dto)` 전에 직접 쓴 코드가 DTO 의 `@readonly`·`@noinput` 필드에 넣던 값은 확장 서비스(여기서는 `DeptService`)에서
엔티티에 넣습니다 - DTO 에 값을 넣는 코드는 그대로 둡니다:

```java
@Override
protected void beforeSave(Dept entity, DeptDTO request) {
    if (request.getDeptCd() != null) entity.setDeptCd(request.getDeptCd()); // 요청이 보낸 값은 여기 오지 않습니다
    super.beforeSave(entity, request);
}
```

2.x 가 생성한 서비스 테스트(`*ServiceTest`)는 2.x CoreService 가 부르는 리포지토리 메서드를 mock 으로 고정해 두었습니다.
v3 CoreService 는 다른 메서드를 부르므로(`deleteById` 는 `findById` 후 `delete`, `delete(searchDTO)` 는 `findAll` 후
`delete`) 그 테스트는 맞지 않습니다 - 새 호출에 맞춰 고치거나 지웁니다(`testCode: "true"` 는 v3 Java 코드에는 테스트를 생성하지 않습니다).

### 되돌리는 법

`publisher.rules` 줄을 지우면 됩니다. 플러그인을 쓰는 레이어드 Java 프로젝트가 2.x 코드로 돌아가려면
`elasticore { output = 'v2' }` 를 적습니다. 그 외에 되돌릴 것은 없습니다 - 다만 병합이 켜진 기본값에서 3.0 코드의 생성
파일에는 첫 줄 `//ecd:` 가 없어서, 2.x 생성기는 그 파일들을(컨트롤러·확장 서비스까지) 2.x 코드로 덮어씁니다. 그 안에서
고친 내용은 git 에서 옮겨 오십시오. 2.x 생성기를 직접 부르는 태스크는 `-Delasticore.rules.v2=true` 로 그 선택을 알립니다.

---

## Spring Boot 4로 올리기 (3.0만)

ElastiCORE 3.0은 Spring Boot 4.0을 지원합니다(2.2는 Spring Boot 3까지).
런타임 의존성을 `elasticore-springboot3` -> `elasticore-springboot4`로 바꾸고 Boot 플러그인을 4.x로 올리면,
ElastiCORE가 Boot 버전을 읽어 enum과 outbox를 Jackson 3에 맞게 생성합니다.
자세한 절차와 직접 고칠 것은 `elasticore-env-guide.md` 3-1장.

---

## 자주 나오는 질문

**Q. 한 번에 전부 바꿔야 하나요?**
아니요. `publisher.rules` 는 도메인별 설정입니다. 도메인 하나만 DDD 로
바꾸고 나머지는 그대로 둘 수 있습니다.

**Q. 멀티 모듈에서도 되나요?**
됩니다. `elasticore.modules` 시스템 프로퍼티는 두 진입점 모두 지원하며,
`module://` 크로스 모듈 네임스페이스 리다이렉트도 그대로입니다.

**Q. 생성 코드를 손으로 고쳐둔 파일이 있는데요?**
고친 내용은 남습니다. `output = 'v2'` 는 2.x 와 같습니다: 내용 해시로 수정을 감지하여 건드리지 않고,
`// Initially generated by ElastiCORE; no longer managed` 표시가 있는 파일은 처음 생성 이후 다시 쓰이지 않습니다.
3.0 코드(`output = 'v3'`)는 고친 파일도 DSL 을 따라갑니다: 고친 내용을 남긴 채 DSL 의 변경을 병합하고, 표시가 있는
파일(컨트롤러, 확장 서비스 ...)은 손대기 전에는 다시 생성되고, 고친 뒤에는 고친 줄과 겹치지 않는 변경만 받습니다
(겹치면 그대로 두고 경고). 2.x 에서 고친 파일은 첫 빌드가 넘겨받습니다 - 첫 줄 `//ecd:` 의 해시로 원래 생성본을
확인할 수 있는 파일만, 나머지는 전처럼 건너뜁니다(위 "`output = 'v2'`" 절, `elasticore-env-guide.md` 9-2).

**Q. 롤백하려면?**
2.x 코드를 유지해 온 프로젝트(`output = 'v2'`, 손으로 쓴 2.x 태스크)는 버전을 되돌리면 됩니다. 3.0 이 남긴 상태가
없습니다 — 단, 위 1·2번에서 삭제한 옛 파일들은 2.x 로 돌아가면 다시 잘못된 위치에 생성됩니다.
3.0 코드로 옮긴 프로젝트(`output = 'v3'`, 플러그인의 기본값)는 버전만 되돌리지 마십시오. 병합이 켜진 기본값에서 3.0 이 쓴
생성 파일에는 첫 줄 `//ecd:` 가 없어서, 2.x 생성기는 그 파일들을 고친 것으로 보지 않고 2.x 코드로 덮어씁니다 - 그 안에서
고친 내용은 사라집니다. 컨트롤러·확장 서비스처럼 `// Initially generated by ElastiCORE` 표시가 있는 파일도 같습니다(2.x 는
그 표시를 첫 줄 `//ecd:` 아래에서만 찾습니다). 3.0 만 만든 파일은 지워지지 않고 남고, `.elasticore/generated-base.zip` 는 2.x 가 읽지
않습니다. 옮기기 전 커밋으로 소스를 되돌린 뒤 버전을 내리십시오. (`elasticore { merge = false }` 로 생성해 온 프로젝트는
파일에 `//ecd:` 가 있어, 2.x 도 고친 파일을 건너뜁니다.)

**Q. 플러그인과 런타임 라이브러리의 버전이 같아야 하나요?**
네. `id 'io.elasticore'` 와 `elasticore-springboot3`(또는 `-springboot4`)를 함께 올리세요: 플러그인의 버전이 생성기의 버전이고,
그것이 생성하는 코드는 그 버전의 런타임 클래스를 부릅니다 - 3.0.261124 부터 `SortCheck`, 3.0.261128 부터 `RefusedWrite`.
옛 런타임으로는 컴파일되지 않습니다.

**Q. ElastiCORE 라이브러리의 SBOM 이 있나요?**
네, 3.0.261127 부터. 배포하는 아티팩트마다 - `elasticore-base`, 두 런타임 라이브러리, Gradle 플러그인 - CycloneDX SBOM(런타임
의존성의 버전, purl, 해시, 라이선스, 공급자)이 있고 jar 처럼 서명되어 있습니다: Maven Central 에서 각 jar 옆의
`<artifactId>-<version>-cyclonedx.json`(서명은 `.asc`)으로, 그리고 각 GitHub 릴리스의 첨부 파일로 받습니다. 고객이나 보안 검토에는
이 파일을 주세요; GitHub 자체의 SPDX 내보내기에는 해시와 공급자가 없습니다. 생성 코드와 jar 는 바뀌지 않았습니다.
