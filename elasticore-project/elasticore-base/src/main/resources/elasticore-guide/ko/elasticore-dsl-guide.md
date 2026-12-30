# ElastiCORE YAML DSL Guide

## 1. YAML DSL 개요

ElastiCORE DSL은 YAML 기반의 도메인 모델 정의 언어입니다.
Entity, DTO, Enumeration, Repository, Transaction Port를 선언적으로
정의하면 빌드 시 Java 또는 Kotlin 코드가 자동 생성됩니다.
**동작:** 표시가 있는 절은 거기서만 동작합니다. **안 됨:** 은 그 밖에서 무엇이 되는지 적습니다 - 빌드 중단, 경고, 또는 생성 안 됨.

| 최상위 키 | 뜻 | 이 문서의 장 |
|---|---|---|
| `entity:` | 엔티티 | 2장 |
| `dto:` | DTO | 4장 |
| `enumeration:` | 열거형 | 5장 |
| `repository:` | 리포지터리 쿼리 | 6장 |
| `port:` | 트랜잭션 포트 | 7장 |
| `domainService:` | 3.1 에서 제거됨 - 직접 쓰는 `@Service` | 8장 |
| `processManager:` | 3.1 에서 제거됨 - 직접 쓰는 리스너 | 8장 |
| `metrics:` | 업무 지표 (매출 = 취소 제외 합계 ...) | 2장 "업무 지표" |

엔티티 안에서는 `fields:` 외에 `commands:` (업무 명령), `states:` (생명주기) 가 같은 들여쓰기로 옵니다 (2장).

### 1.1 문법은 여섯 가지 원칙이 전부입니다

개발자가 손으로 쓰고 리뷰어가 읽는 형식입니다. 새 기능이 생겨도 아래 원칙 밖의 모양은 만들지 않습니다.

| # | 원칙 | 예 |
|---|---|---|
| 1 | **한 줄이 한 필드** — 저장·검증·검색·노출을 그 줄이 정합니다 | `name: string(30)! @search(like)` |
| 2 | **흔한 것은 타입 옆 기호** | `(30)` 길이, `!` 필수, `(10.2)` 정밀도 |
| 3 | **엔티티 단위 규칙은 `meta:` 한 줄** | `meta: entity @root @editable @expose(20) @access(read=public)` |
| 4 | **기본값이 있다** — 다른 것만 적습니다 | `@expose(20)` 만 적어도 생성·조회·검색·페이지·REST (수정은 DDD 번들에서 `@editable` 루트·필드에만) |
| 5 | **YAML 섹션이 개념** | `entity`, `dto`, `enumeration`, `states`, `metrics`, `port` |
| 6 | **`--` 뒤는 설명** — 모델이 곧 문서 | `-- 판매 단위 (Large, Male Puppy ...)` |

한 줄을 뜯어 보면 (pet store 의 `Item`):

```yaml
unitCost:  money(10.2)!  @min(0.01, 'price must be positive')  @terms(price, 가격)
```

| 조각 | 뜻 |
|---|---|
| `unitCost` | 이름 |
| `money(10.2)` | 타입과 정밀도 (전체 10자리, 소수 2자리) |
| `!` | 필수 |
| `@min(0.01, 'price must be positive')` | 규칙과 그 메시지 |
| `@terms(price, 가격)` | 사람들이 이 값을 부르는 말 (BI·AI 가 찾는 동의어) |

이 한 줄이 생성한 것 (실제 생성물 그대로):

| 어디에 | 생성물 |
|---|---|
| JPA 엔티티 | `@Column(name = "unit_cost", nullable = false, precision = 10, scale = 2)` + `Money` 변환기 |
| 요청 DTO (400 검증) | `@NotNull` `@DecimalMin(value = "0.01", message = "price must be positive")` |
| TypeScript 검증 | `else if (value.unitCost != null && Number(value.unitCost) < 0.01) errors.unitCost = "price must be positive";` |
| 의미 모델 (Apache Ossie) | `unit_cost` 필드, `synonyms: ["price", "가격"]` |

손으로 쓰면 네 곳에 같은 사실을 네 번 적고, 하나를 빠뜨려도 빌드는 됩니다. 여기서는 한 줄을 고치면 네 곳이 함께 바뀝니다.

**새 기능도 같은 모양입니다.** 배울 문법이 기능마다 늘어나지 않습니다.

| 기능 | 모양 | 예 (pet store) |
|---|---|---|
| 생명주기 | `명령: 시작 -> 도착` 한 줄 | `ship: PLACED -> SHIPPED` |
| 지울 수 있는 상태 | 같은 `states:` 안의 한 줄 | `delete: CANCELLED` |
| 업무 지표 | `이름: 식 @표시 -- 설명` 한 줄 | `revenue: sum(PurchaseOrder.total) where status != CANCELLED @terms(sales, 매출액) -- 매출 ...` |
| 권한·소유 | `meta:` 줄의 표시 | `@owner(customerId) @access(read=owner, create=user, cancel=owner)` |
| 다른 컨텍스트의 타입 | 단순 이름 | `product: Product` (`shop:Product` 는 두 도메인이 같은 이름을 선언했을 때만) |

DSL 이 잘못되면 생성기가 **한 문장으로** 무엇이 틀렸고 어떻게 고치는지 말합니다
(`... names SHIPED, which OrderStatus does not have (it has PLACED, SHIPPED, CANCELLED)`). 사람이든 AI 든 그 문장을
보고 바로 고칩니다.

**콜론 앞의 이름도 아무도 읽지 않으면 알려 줍니다** (3.0 코드 `elcore3`, `elcoreValidate -Pstrict` 는 실패, 3.1.0-rc6 부터):
섹션(`entitys:`), 선언이나 메서드의 키(`fields:` 를 `field:` 로), `env.yml` 의 설정(`maxPagesize:`). 하나마다 DSL 경고가 나오고,
경고에는 파일과 줄, 가장 가까운 이름이 들어 있습니다.

```
src/main/resources/blueprint/shop/model/order.yml:4: [shop] Order: field: is no key of a declaration of entity: - did you mean fields:?; it is ignored
```

직접 지은 이름은 검사하지 않습니다: 엔티티, 필드, 명령, `annotations:` 아래의 이름, 그리고 앵커(`&name`)를 두려고 `x-` 나 점으로 시작하게 쓴
섹션. 자체 규칙 세트를 더한 프로젝트는 어떤 설정이든 읽을 수 있으므로 설정도 검사하지 않습니다.

**가리키는 대상이 없는 이름도** 가장 가까운 이름과 함께 알려 줍니다: 같은 이름의 엔티티가 없는 `repository:` 항목, `@template` 이나
`@aggregate` 의 엔티티, `mappedBy`, `@joinBy`, `@fk` 의 필드 (`[shop] repository order: no entity has the name - did you mean Order?; its queries are written nowhere`).

- 파일 위치: `src/main/resources/blueprint/{domain}/`
- 파일 확장자: `.yml`
- 파일 구성: 모델 타입별 분리 권장 (entity.yml, dto.yml 등)
- **한 이름은 도메인 안에서, 어느 파일이든, 한 번만 선언합니다.** 같은 엔티티가 두 파일에 있어도 합쳐지지 않습니다. 하나만
  쓰이고 다른 하나의 필드는 생성되지 않습니다. 두 브랜치가 각자 파일에 `Order:` 를 추가하고 충돌 없이 병합되면 이렇게 됩니다.
  DTO, enum, 포트, 리포지토리, 지표도 같고, 한 파일에서 같은 키를 두 번 쓴 경우(`fields:`, 필드, 상수)도 같습니다.
  3.1.0 부터 빌드가 두 위치를 함께 DSL 경고로 알려 줍니다
  (`elcoreValidate -Pstrict` 는 실패하고, 2.x 코드의 빌드는 출력만 하고 계속합니다):
  `.../shop/a.yml:12: [shop] entity Order is declared twice, here and in .../shop/b.yml:30 - the entity is the one in b.yml, without the fields of this one; rename one, or write them as one`
- **두 이름이 소스 파일 하나가 될 때도 경고합니다.** 한 패키지(`namespace.base` 의 구성)에 있는 같은 이름의 엔티티와 enum,
  그리고 대소문자만 다른 이름입니다. `Order` 와 `order` 는 Windows 와 macOS 에서 같은 파일이므로 Linux 에서 빌드해도 경고합니다.
  `Order` 엔티티에서 생성되는 `OrderDTO` 가 있는데 DTO `OrderDto` 를 선언한 경우도 같습니다.
  두 도메인이 한 패키지에 `Order` 를 하나씩 두면, 함께 쓰는 파일을 모두 적어 한 번 경고합니다 (TypeScript 클라이언트는 폴더가 하나입니다):
  `.../shop/a.yml:12: [shop] entity Order here and [crm] entity Order in .../crm/a.yml:2 are written as one file, com.acme.domain.model.Order, and only one of them is left; the same goes for OrderService, OrderDTO; rename one - elcoreValidate does not pass with both`
- **타입 이름이 Java 의 타입 이름과 같아도 됩니다**(`Currency`, `Record`, `Locale`, `Module`. 3.0 Java 코드, 3.1.0 부터). 생성된
  코드가 모델의 타입을 import 합니다. 생성된 코드가 직접 쓰는 이름은 리포지토리가 있는 엔티티에서 DSL 경고가 나옵니다(`Page`, `List`,
  `Function`, `Sort`, `Optional`). 첫 글자를 소문자로 바꾸면 Java 의 예약어가 되는 이름은 빌드가 멈춥니다(`Return`, `Case`,
  `Package`): 코드가 리포지토리를 그 이름으로 부르기 때문입니다. 엔티티 이름을 바꾸고 테이블은 그대로 두세요: `ReturnOrder` 와 `@table(returns)`.
  Kotlin 에서도 3.1.0 부터 같은 경고가 나옵니다. Kotlin 코드가 쓰는 이름(`Unit`, `Number`, `Any`, `Collection`, `Boolean`)은 경고하고, Kotlin 의
  예약어(`When`, `Object`, `Val`)는 빌드가 멈춥니다. 모든 Kotlin 파일에 있는 타입(`Unit`, `Number`, `String`)은 리포지토리가 없는 엔티티에서도
  경고하고, `Boolean`, `Long`, `Map` 등은 enum 에서도 경고합니다.
- **생성된 한 클래스에 대소문자만 다른 두 필드가 있어도 경고합니다**(`itemNo`, `itemno`, 3.0 코드). Java 클래스에 getter 가 하나만
  생겨서 값 하나를 잃거나 컴파일이 되지 않습니다. enum 의 상수는 대소문자만 달라도 됩니다.
- 빌드 명령: `./gradlew build` 또는 `./gradlew elcore`
- 환경설정: `env.yml` (상세는 elasticore-env-guide.md 참조)

---

## 2. Entity 정의

### 기본 구조
```yaml
entity:
  EntityName:
    meta: entity [@annotations]
    fields:
      fieldName: fieldType [@annotations] -- comment
      fieldName: fieldType [@annotations] -- label | description  # 확장형: "|" 로 label 과 description 분리
```

**`--` 주석 파서 동작**
- 단순형 (`-- text`) → `@label(text)` 어노테이션 생성
- 확장형 (`-- label | desc`) → `@label(label)` + `@desc(desc)` 두 어노테이션 생성
- **`meta:` 줄에서는** 엔티티를 설명한다: `meta: entity @expose -- 수리 주문 | 접수한 수리 한 건이 한 행`. 라벨은
  화면의 제목이다(TypeScript 클라이언트의 `XxxMeta`). 긴 설명은 ` | ` 뒤에 쓰거나 `meta:` 옆에 줄을 따로 두어
  `desc: 접수한 수리 한 건이 한 행` 으로 쓴다. 둘 다 있으면 `desc:` 를 쓴다. 3.1.0 부터 컨트롤러의 OpenAPI 태그 설명과
  시맨틱 모델(`ossie-export`) 데이터셋의 설명(라벨 다음)에 들어간다. `desc:` 는 라벨로 쓰이지 않는다. 설명만 있는 엔티티에는
  제목이 없고, 빌드가 그 엔티티 이름을 알려 준다.
- 텍스트는 쓴 그대로이다. `=`, `,`, 괄호도 텍스트의 일부이고 파라미터로 읽지 않는다.
  `-- 기간(월) (1 = 다음 달 같은 날, 없으면 그 달 말일)` 은 그 전체가 라벨이다.
- 어노테이션은 `--` 앞에 쓴다. 텍스트 안에서는 그냥 단어이다: `-- not @expose` 는 아무것도 노출하지 않는다 (3.0 코드, 3.1.0 부터). 3.1.0-rc5 까지는 여기서도 읽었고 2.x 코드는
  지금도 읽으므로, 빌드가 그런 줄을 알려 준다: 뜻한 어노테이션이면 `--` 앞에 쓰고, 설명이면 `@` 없이 쓴다.
- **DSL 보다 YAML 이 먼저 줄을 읽는다.** 라벨에 다음 두 가지가 있으면 값 전체를 따옴표로 감싸야 한다:
  - `": "` (콜론과 공백) 은 매핑의 시작이다. 파일이 로드되지 않는다 - `LOAD ERROR`, `mapping values are not allowed here`,
    그리고 `the label of versionNo contains ': ' - quote the whole value or reword it`.
  - `" #"` (공백과 샵) 은 YAML 주석의 시작이다. 라벨이 그 앞에서 조용히 끝난다 (`-- price #2` 의 라벨은 `price`).

  타입과 마크까지 값 전체를 감싼다: `versionNo: "int -- version: raised when the same kind is uploaded again"`.
  작은따옴표 안에서는 아포스트로피를 두 번 쓴다: `owner: 'string(30)! -- owner''s name: as signed'`.

**런타임에서 주석 문자열 조회**
- `field.getDescription()` → `--` 주석 텍스트 반환 (label 우선, 없으면 desc 로 폴백). `v2.2.260421-2+` 부터 지원
- `field.getAnnotationValue("label")`, `field.getAnnotationValue("desc")` → 각 어노테이션 값 직접 조회 (기존 방식, 계속 유효)

### 다른 언어의 라벨 (`@label(en=...)`)

> **동작 범위:** 생성기가 쓰는 모든 모드·언어·아키텍처(JPA, MyBatis, MongoDB; Java, Kotlin) - 모델 정보이다.
> 라벨 번들은 v3 번들이 API 가 있는 도메인(`@expose`)에 쓰고, TypeScript 클라이언트의 `labels`, `XxxMeta`,
> `XxxLabels` 는 `ts-model`, synonyms 는 `ossie-export` 가 쓴다(enumeration 의 코드: 아래).

`--` 텍스트가 도메인 언어의 라벨이다. 같은 라벨을 다른 언어로는 같은 줄의 `@label` 에 `언어=텍스트` 로 쓴다 -
필드 줄과 `meta:` 줄(entity, DTO, enumeration) 모두:

```yaml
entity:
  Item:
    meta: entity @root @expose(50) @label(en=Item for sale, ja=販売単位) -- 판매 단위
    fields:
      name:     string(30)!   @label(en=Name) -- 이름
      unitCost: money(10.2)!  @label(en=Unit cost, ja=単価, zh-TW=單價) -- 단가 | VAT 포함 판매가
```

- 키는 언어 태그다: `en`, `ja`, `pt-BR`, `zh-TW`. 한 가지 꼴로 읽는다 - `pt_BR`, `PT-br` 도 `pt-BR` 이고, 이것이
  TypeScript 키다. 번들 파일은 `_` 로 쓴다(`_pt_BR`) - `ResourceBundle` 이 찾는 이름이다.
- 값은 다음 쉼표까지(공백과 아포스트로피 포함, `en=Owner's name`)이고, 쉼표가 들어가면 따옴표로 감싼다
  (`en="Cost, per unit"`). 한 줄의 `@label(...)` 여러 개는 하나의 라벨이다.
- 직접 쓴 `@label` 만 이렇게 읽고, `--` 텍스트는 아니다: `-- sum = price * qty` 는 라벨
  `sum = price * qty` 이다.
  언어 태그가 아닌 키가 있는 `@label(...)` (`@label(en=Unit cost, note=x)`) 은 2.x 처럼 읽고,
  빌드가 경고한다(`DSL_WARN`).
- 있는 언어만 쓴다. `@label(...)` 이 없는 필드는 모든 언어에서 `--` 라벨이다.
- `--` 라벨과 `| 설명` 은 전과 같이 읽힌다. `field.getAnnotationValue("label")` 은 여전히 `단가`,
  `field.getAnnotationValue("label.en")` 은 `Unit cost`. 룰은 `FieldSpec.labelTranslations()`,
  `EntitySpec.labelTranslations()` (언어 -> 텍스트) 로 모두 읽는다.
- 번역이 하나도 없는 도메인은 전과 똑같이 생성된다.

생성되는 것:

1. **라벨 번들** - 메시지 번들(`i18n/<domain>-messages.properties`) 옆에:
   ```properties
   # src/main/resources/i18n/petstore-labels.properties - 모든 라벨, "--" 텍스트 그대로
   Item=판매 단위
   Item.name=이름
   Item.unitCost=단가
   # petstore-labels_en.properties, _ja, _zh_TW - 그 언어로 쓴 라벨
   Item=Item for sale
   Item.name=Name
   Item.unitCost=Unit cost
   ```
   키: 타입의 라벨은 `Type`, 필드의 라벨은 `Type.field` (entity 와 DTO 의 필드, enumeration 은 자체 라벨),
   `label_en` 컬럼이 있는 enumeration 의 상수는 `Enum.CONSTANT` (아래). 번역이 없는 라벨은
   `ResourceBundle` 처럼 기본 파일로 간다. 둘 다 생성 파일이다 - 파일이 아니라 DSL 을 고친다. Spring 은 다른 번들처럼
   읽는다 - `spring.messages.basename` 에 이름을 더하고(`messages,i18n/petstore-labels`) `MessageSource` 에
   요청의 `Locale` 로 `Item.unitCost` 를 물으면 된다(서버가 그리는 화면, 내보내기 파일의 열 제목 등).
   `spring.messages.fallback-to-system-locale: false` 도 둔다 - Spring Boot 의 기본값(`true`)이면
   파일이 없는 언어는 `--` 라벨이 아니라 서버 머신 언어의 파일을 받는다
   (영어 서버면 영어).
2. **TypeScript 클라이언트** - `XxxFields` 의 각 필드 항목에 `labels` 가 붙는다:
   ```ts
   unitCost: { label: "단가", labels: { en: "Unit cost", ja: "単価", "zh-TW": "單價" }, required: true },
   ```
   화면은 `ItemFields.unitCost.labels.en` 을 쓰고, 번역이 없는 언어에서는 `label` 을 쓴다.
   타입 자체의 라벨은 `XxxMeta` (`XxxFields` 와 같은 `Xxx`)이고, 타입에 `meta:` 라벨이 있을 때만 쓴다 - 자기 라벨이
   없는 DTO 는 엔티티의 것을 쓴다. 라벨에 번역이 없으면 `labels` 는 `{}` 이다:
   ```ts
   export const ItemMeta: { label: string; labels: Record<string, string> } = { label: "판매 단위", labels: { en: "Item for sale", ja: "販売単位" } };
   ```
   파일이 그 이름을 이미 import 하거나 선언하면(`ItemMeta` 라는 타입의 필드) 쓰지 않는다.
3. **Apache Ossie 시맨틱 모델** - 번역은 필드(와 데이터셋)의 `ai_context.synonyms` 에 `@terms` 단어 다음으로 들어간다.
   그 언어로 물어도 같은 필드를 찾는다. `description` 은 `--` 라벨 그대로다(데이터셋은 설명이 함께 들어간다).

번역되지 않고 도메인 언어로 남는 것: Javadoc, `@Schema(description)`, `@Comment`, DB 컬럼 주석, 검사의 기본 문장
(`"<label> is not in the expected form"`) - 응답 문장은 메시지 번들로 번역한다(`elasticore-rule-guide.md`, "오류 코드와 다국어").
그 번들의 생명주기·불변식 거절 문장은 필드·엔티티·상태를 응답 언어의 이 라벨로 부른다. 화면이 자기 말로 쓰려면
TypeScript 클라이언트의 `validateXxxCodes` 를 읽는다(같은 절).

#### enumeration 의 다른 언어 라벨 (`label_en` 컬럼)

enumeration 의 상수 줄(`SHIPPED: SHP, Shipped`)에는 `@label` 을 쓰지 않는다: 다른 언어의 라벨은 enumeration 의
컬럼이고, 이름은 라벨 컬럼을 따른다 - `<라벨 컬럼>_<언어>`:

```yaml
enumeration:
  OrderStatus:
    meta: enum @db(code) @json(code)
    fields:
      code:       string(3) @code
      name:       string(30)
      name_en:    string(30)
      name_zh_TW: string(30)
    enum:
      PENDING: PEN, 대기, Pending, 待處理
      SHIPPED: SHP, 배송, Shipped
```

- 라벨 컬럼은 TypeScript 클라이언트의 `XxxLabel` 이 보여 주는 컬럼이다: `@label` 이 붙은 필드(enumeration 필드의 `--`
  주석도 그렇다), 없으면 이름이 `label`, `name`, `desc`, `description`, `title` 인 첫 필드.
- 스네이크 꼴이고 접미사가 두 글자 ISO 639-1 언어로 시작하는 텍스트 컬럼만 읽는다: `name_en`, `name_ja`,
  `name_pt_BR` (`pt-BR`). `nameEn`, `name_kor`, `name_old`, 숫자 컬럼(`name_no: int`)은 보통 컬럼이다.
  텍스트 `name_id` 는 인도네시아어, `name_no` 는 노르웨이어다 - 그런 컬럼은 다른 이름으로 둔다. 번역 컬럼 옆에서
  접미사가 언어가 아닌 텍스트 컬럼(`name_en` 옆의 `name_kor`)은 보통 컬럼이고, 빌드가 경고한다(`DSL_WARN`).
- 컬럼을 빠뜨린 줄(위의 `SHIPPED` 는 `zh-TW` 가 없다)은 그 언어의 라벨이 없다: 라벨 컬럼을 보여 준다.
  컬럼은 enumeration 의 컬럼 그대로다 - Java, Kotlin enum 에는 속성으로 들어간다.
- TypeScript 클라이언트는 그대로인 `OrderStatusLabel` 옆에 같은 키로 `OrderStatusLabels` 를 받는다:
  ```ts
  export const OrderStatusLabels: Record<OrderStatus, Record<string, string>> = {
      [OrderStatus.PENDING]: { en: "Pending", "zh-TW": "待處理" },
      [OrderStatus.SHIPPED]: { en: "Shipped" },
  };
  ```
- 라벨 번들에는 `OrderStatus.PENDING` (상수 이름이고, 저장 코드 `PEN` 이 아니다)이 들어간다 - 기본 파일에는 라벨 컬럼,
  언어별 파일에는 그 번역. 이런 컬럼만 있어도 번들을 쓴다.
- Apache Ossie 내보내기(`ossie-export`)는 코드마다 그 라벨들을, 라벨 다음에 언어 이름 순으로 준다:
  `ai_context: "Codes: PEN = 대기 (en: Pending, zh-TW: 待處理), SHP = 배송 (en: Shipped)"` (`@terms` 가 있으면
  `instructions`), 그리고 필드의 `ELASTICORE` 확장에 `codes` 옆에 데이터로:
  `"code_labels": {"PEN": {"en": "Pending", "zh-TW": "待處理"}, "SHP": {"en": "Shipped"}}`. 라벨 컬럼은 `codes` 와
  같이 `label`, `name`, `desc` 라는 이름의 첫 필드다.
- 생명주기 거절 문장은 상태를 이 컬럼으로 부른다(`elasticore-rule-guide.md`).
- 이런 컬럼이 없는 enumeration 은 전과 똑같이 생성된다.

### Meta 어노테이션
| 어노테이션 | 설명 |
|-----------|------|
| `@abstract` | 추상 엔티티 (상속 전용, 테이블 생성 안됨) |
| `@abstract(entity)` | 추상 `@Entity`, 계층의 루트: 리포지토리 하나와 서비스 하나로 하위 클래스를 함께 읽음, 생성 없음 |
| `@extend(Parent)` | 부모 엔티티 상속 |
| `@expose(n)` | REST Controller + Service + SearchDTO 생성. n = 페이지 크기 |
| `@service(n)` | Service + SearchDTO 생성 (Controller 제외). n = 페이지 크기 |
| `@repository` | Repository 와 도메인 helper 의 getter(`helper.getXxx()`)만 생성, Service·API 없음 - 직접 쓴 코드가 읽고 쓰는 테이블용 (3.0 JPA, 3.0.261113-rc13 부터) |
| `@pageable` | 페이징 지원 |
| `@audited` | JPA Envers 감사 대상 |
| `@dto` | DTO 생성 가능 표시 |
| `@embeddable` | JPA Embeddable 타입 |
| `@table(name)` | 테이블명 직접 지정 |
| `@schema(name)` | DB 스키마 지정. `@Table(schema="name")` 생성. Since: 2.1.260409 |
| `@Index(name="idx", columnList="col1,col2")` | 테이블 인덱스 정의 |

#### DDD 룰셋의 meta 어노테이션

아래는 `ddd-springboot` / `hexagonal-springboot` 계열 번들을 선택한 프로젝트에서만
동작합니다. 파라미터와 생성물 예시는 `elasticore-annotation-guide.md` 를 보세요.

| 어노테이션 | 한 줄 뜻 |
|-----------|---------|
| `@root` | 이 엔티티가 애그리거트 루트다 (다른 루트의 목록에 담기는 루트에만 필수) |
| `@aggregate(Root)` | 이 엔티티는 그 루트의 멤버다 (보통 불필요 - `@root` 의 `@OneToMany` 목록에서 추론) |
| `@event(A, B)` | 루트에 일어날 수 있는 일. 이벤트 클래스 + 발생 메서드 생성 |
| `@invariant(조건, '메시지')` | 루트가 항상 참으로 유지하는 것. 행이 쓰일 때 검사 |
| `@factory(name)` | 유효한 애그리거트를 만드는 자리 (generate-once) |
| `@behavior` | 필드에 붙이면 요청으로 보낼 수 없고 업무 메서드로만 바뀜. (루트는 적지 않아도 `XxxBase` + `Xxx` 로 분리됨. 나뉘지 않는 `@editable` 루트·멤버에서는 경고만 - 거기서는 `@readonly`) |
| `@specification` | 3.1 에서 제거됨 - static `Predicate` 를 직접 씁니다 (annotation guide, `@specification`) |

`@invariant` 의 조건 문법은 **필드·비교·리터럴**로 제한됩니다
(`items.size > 0`, `totalAmount > 100`, `notes notNull`, `items notEmpty`).
`>=`·`<=`·`==`·`!=` 로 비교합니다. `=` 하나와 `:` 는 쓸 수 없습니다 — 각각 DSL 애노테이션 파서와
YAML 이 다르게 읽기 때문입니다. 자세한 이유는 annotation guide 에 있습니다.

### 필드 어노테이션
| 어노테이션 | 설명 |
|-----------|------|
| `@id` | 기본키 |
| `@sequence` | 자동 증가 시퀀스 |
| `@genid` | 사용자 정의 ID 생성기 |
| `@length(n)` | 문자열 최대 길이 |
| `@default(value)` | 기본값 |
| `@search(like\|eq\|between\|in)` | 검색 조건 (annotation-guide 참조). `@searchFlag(<이름>, isNull)` 은 예/아니오 검색 속성 `<이름>: Boolean` 을 더함 - `isNotNull`, `isTrue`, `isFalse`, `isEmpty`, `isNotEmpty` 도 (v3 번들, annotation-guide 3.4.2. `@search(isnull)` 은 폐기 예정). `words:a, b.c` (콜론 뒤 공백 없이) - 여러 필드를 찾는 검색창 하나 (annotation-guide 4.2.2) |
| `@updatable(false)` | 수정 불가 필드 |
| `@transient` | 컬럼에도 문서에도 없는 필드: 클래스와 DTO 에만 있고 행에는 없음 (annotation guide) |
| `@readonly` / `@noinput` | 서버가 정하는 필드: 응답에는 나가고 요청으로는 받지 않음. v3 번들은 매퍼도 DTO -> 엔티티로 쓰지 않고 DTO 의 `@NotNull`·`@NotBlank` 를 뺌 (annotation-guide §2.2) |
| `@ref(path)` | 연관 엔티티의 필드 참조. 경로는 엔티티 이름이 아니라 이 엔티티의 연관 필드로 시작함(`model.id`, `customer.name`). 3.0 코드는 `@ref(Customer.name)` 을 `customer` 로 읽고, 엔티티에 `modelId` 가 있으면 `modelId @ref(Model.id)` 를 그 컬럼 그대로 복사하며, 각각 경고로 알림. 2.x 코드는 그런 필드를 매퍼에서 뺌. 연관 없이 다른 엔티티의 키를 담는 컬럼은 `@fk(Model.id)` |
| `@dtype(type)` | DTO 변환 타입 지정 |
| `@cascade(ALL\|PERSIST\|MERGE\|REMOVE)` | 연관관계 cascade. `@ManyToOne` 에는 적용되지 않음 |
| `@OneToMany(mappedBy="field")` | 키를 가진 상대편 필드. schema.yml 은 이를 `@relation(mappedBy="field")` 로 보여 주지만 DSL 은 읽지 않음 |
| `@fetchjoin` | JOIN FETCH 자동 적용 (N+1 방지) |
| `@notaudited` | 감사 제외 |
| `@column(name)` | 컬럼 이름 (`@col`, `@db` 도 같음) - enum 필드는 3.1.0 부터. 이름만 정하며, 나머지는 `@unique`, `!`, `string(n)` 으로 적습니다 |
| `@env:annotationName` | env.yml 정의 어노테이션 참조 |

### 관계 어노테이션

Entity 타입 필드는 **기본적으로 `@ManyToOne`이 자동 적용**됩니다. `@OneToOne`, `@ManyToMany`를 사용하는 경우에만 명시적으로 지정하면 됩니다.

```yaml
fields:
  parent: ParentEntity                          # @ManyToOne 자동 적용 (생략 가능)
  parent: ParentEntity @ManyToOne               # 위와 동일 (명시적 지정)
  children: List<Child> @OneToMany(mappedBy="parent")
  profile: Profile @OneToOne
  tags: List<Tag> @ManyToMany
```

#### FK 컬럼명 지정

Entity 참조 필드에 `@column` (또는 `@col`)을 사용하면 `@JoinColumn(name=...)`이 생성됩니다. 미지정시 JPA 기본 규칙(필드명 + `_id`)이 적용됩니다.

```yaml
fields:
  comment: Comment                              # JPA 기본: comment_id
  comment: Comment @column(parent_comment_id)   # @JoinColumn(name="parent_comment_id")
  comment: Comment! @col(parent_comment_id)     # @JoinColumn(name="parent_comment_id", nullable=false)
```

`!`가 붙은 관계는 자동 생성 DTO(`@expose`/`@service`)에서 **FK id 필드가 필수**입니다. 저장 요청은 이 필드를 보냅니다.
이름은 `필드명 + 대상 @id` (`post: Post!`, 키 `postId` -> `postPostId`; 키가 `id`이면 `topic: Topic!` -> `topicId`).
응답용 중첩 DTO(`post`)는 요청에서 선택입니다. v3 · Kotlin · TypeScript 생성 기준(3.0.261022-rc1부터)이고, 2.x와
`jpa-springboot` 호환 출력은 이전처럼 중첩 DTO에 `@NotNull`이 붙습니다 -
`elasticore-annotation-guide.md` "필수 관계 (`!`): 저장 요청은 FK id 필드를 보낸다".

### Entity 예시
```yaml
entity:
  AuditEntity:
    meta: entity @abstract
    fields:
      createdBy: string(20) @updatable(false) @jpa:org.springframework.data.annotation.CreatedBy
      createDate: datetime @updatable(false) @jpa:org.springframework.data.annotation.CreatedDate
      lastModifiedBy: string(20) @jpa:org.springframework.data.annotation.LastModifiedBy
      lastModifiedDate: datetime @jpa:org.springframework.data.annotation.LastModifiedDate

  Board:
    meta: entity @expose(50) @extend(AuditEntity) @Index(name="idx_board_type", columnList="board_type")
    fields:
      bid: long @id @sequence -- Board ID
      name: string(100)! @search(like) -- Board name
      boardType: BoardType -- Board type enum
      articles: List<Article> @dtype(List<ArticleDTO>) @OneToMany(mappedBy="board")

  Article:
    meta: entity @expose(50) @extend(AuditEntity)
    fields:
      aid: string @id @genid -- Article ID
      title: string(200)! @search(like) -- Title
      content: text -- Body
      price: bigdecimal(10.2) @search(between) -- Price (precision 10, scale 2)
      board: Board @fetchjoin -- Parent board (ManyToOne 자동 적용)
```

### 업무 명령 (`commands:`) - DDD 번들
> **동작:** ddd, hexagonal · **안 됨:** layered (경고, 생성 안 됨)

CRUD 는 "이 필드들을 바꿔라" 이고, 도메인은 "이 수주를 확정해라" 라고 요청받습니다. 엔티티에
`commands:` 를 쓰면 명령 하나가 **엔드포인트부터 규칙까지 한 길**로 생성됩니다.

```yaml
SalesOrder:
  meta: entity @root @expose(20)
  fields:
    orderId: string(36) @id @genid
    status: OrderStatus @behavior
  commands:
    confirm:                     # 파라미터 없음
    ship:                        # 파라미터는 필드처럼 쓴다 (검증 어노테이션도 그대로)
      warehouse: string(20)!
    cancel:
```

| 생성물 | 내용 | 파일 성격 |
|---|---|---|
| `POST /api/erp/salesOrder/{orderId}/ship` | 컨트롤러 메서드 (camelCase 명령은 kebab-case 경로: `shipPartially` -> `/ship-partially`) | 새 컨트롤러에 생성 |
| `SalesOrderShipCommand` | 파라미터가 있는 명령의 요청 DTO (`@NotNull`, `@Size` 등) | 재생성 |
| `SalesOrderUseCase.ship(orderId, command)` | 인바운드 포트 | 재생성 |
| `SalesOrderCoreService.ship(...)` | 불러오기 -> `entity.ship(warehouse)` -> 저장, 트랜잭션 | 재생성 |
| `SalesOrderBase`: `abstract void ship(String warehouse)` | 약속 - 행위 클래스가 지킴 | 재생성 |
| `SalesOrder.ship(String)` | 규칙 - 쓸 때까지 예외를 던지는 틀(500); 나중에 더한 명령도 틀을 받고, 고친 클래스에는 병합 (병합이 닿지 않는 클래스는 받지 않음: 컴파일 오류) | 개발자 소유 |

- 규칙은 생성하지 않습니다. 상태 검사, 값 변경, 이벤트 발생은 `SalesOrder` 에 직접 씁니다.
- 명령이 애그리거트 밖의 일(재고 차감처럼 도메인 서비스·다른 포트)을 필요로 하면 확장 서비스
  (`SalesOrderService`)에서 `ship(orderId, command)` 를 override 합니다.
- 파라미터는 **값**입니다. 다른 애그리거트는 식별자로 받고(`itemCode: string(20)`) 서비스에서 불러옵니다
  - 엔티티 타입 파라미터는 DSL 경고.
- 명령은 행위 클래스가 있는 루트(= `@editable` 이 아닌 단일 키 루트)에만 생성됩니다. 그 밖에는 DSL 경고 후 무시.
  layered 도 3.0.261125 부터 그렇습니다(그 전에는 아무 말 없었음): `... declares commands: (ddd-command), which the selected rules do not enforce ...
  The commands are not served, and the TypeScript client offers none.` TypeScript 클라이언트는 서버가 제공하는 곳에서만 명령 함수를
  씁니다(그 전에는 layered 나 `@editable` 루트의 클라이언트가 없는 엔드포인트를 불러 404 였음).
  3.1 부터 layered 엔티티의 **`states:` 이동**은 그 CoreService 의 명령입니다("생명주기", 9. layered 에서); 이동이 아닌
  명령이나 `commands:` 가 파라미터를 준 이동은 여전히 경고하고 제공하지 않습니다.
- **`@editable` 필드가 하나도 없는 루트**는 PUT(`update`, `batchUpdate`)을 만들지 않습니다: API 는
  생성·조회·삭제와 명령입니다.

### 생명주기 (`states:`)
> **동작:** ddd, hexagonal (행위 클래스에서); layered 는 3.1 부터 (CoreService 에서, 이동만 - 9.); JPA, MyBatis,
> MongoDB (layered; 3.1 부터 ddd, hexagonal); Java, Kotlin · **안 됨:** ddd·hexagonal 의 `@editable` 루트 (경고)

"주문은 접수(PLACED)로 시작해서, 배송하면 SHIPPED, 취소하면 CANCELLED" 처럼 **상태가 어디서 어디로만
바뀌는 규칙**은 코드 대신 DSL 에 씁니다. 명령 메서드(`ship()`, `cancel()`)의 본문까지 생성되므로
행위 클래스에 손으로 쓸 것이 없습니다.

layered 에서는(3.1 부터) 같은 `states:` 가 행위 클래스 대신 엔티티의 CoreService 에 쓰입니다: 엔티티는 평범한
데이터로 남고, 이동마다 자기 훅을 가진 명령이 됩니다 - 9. 을 보세요. ddd·hexagonal 에서 `@editable` 루트(행위 클래스
없음)의 생명주기는 이렇게 알립니다(3.0.261125 부터):
`[Product] Device states.status: the commands approve, reject, revoke are written only for a root with a behaviour class (a root that is
not @editable, with architecture = 'ddd' or 'hexagonal'); Device gets its initial state only.`

#### 1. 세 곳이 이렇게 연결됩니다

```yaml
enumeration:
  OrderStatus:                         # (1) 상태 목록 = enum 의 상수 이름
    meta: enum @db(code) @json(code)
    fields:
      code:  string(3) @code
      label: string(20)
    enum:
      PLACED:    PLC, Placed
      SHIPPED:   SHP, Shipped
      CANCELLED: CAN, Cancelled

entity:
  PurchaseOrder:
    meta: entity @root @expose(20) @event(Placed(total), Shipped, Cancelled)
    fields:
      orderId: string(36) @id @genid
      status:  OrderStatus             # (2) 상태를 담는 필드. 타입이 (1) 의 enum
    states:
      status:                          # (3) 키 = (2) 의 "필드 이름"
        initial: PLACED                #     새 주문의 시작 상태 (예약어 initial)
        ship:    PLACED -> SHIPPED     #     명령 이름: 시작 상태 -> 도착 상태
        cancel:  PLACED -> CANCELLED
```

- **어느 필드의 생명주기인가**: `states:` 바로 아래의 키(`status`)가 **필드 이름**입니다.
  타입 이름(`OrderStatus`)이 아닙니다. 그래서 같은 enum 을 쓰는 필드가 둘이어도 헷갈리지 않습니다.
- **상태 이름은 어디서 오나**: 그 필드의 타입인 enum 의 **상수 이름**(`PLACED`)입니다.
  DB/JSON 코드값(`PLC`)이 아닙니다. enum 에 없는 이름을 쓰면 빌드 경고가 나고 생명주기 전체가 빠집니다
  (아래 "빌드 경고" 표).
- **엔티티에 버전을 두세요**: 같은 순간에 보낸 두 명령은 둘 다 `PLACED` 를 읽으므로 `ship` 과 `cancel` 이 함께 통과하고 나중 것이 남을 수 있습니다.
  `version: long @jpa:Version` 필드가 있으면 모든 저장소에서 두 번째 명령을 409 로 거절합니다. 없으면 빌드가 알려 줍니다.
- **`initial` 말고 나머지 키는 모두 명령**입니다. `ship:` 이라고 쓰면 `ship()` 명령과
  `POST /api/.../{id}/ship` 이 생깁니다. `commands:` 에 따로 적지 않아도 됩니다
  (명령에 파라미터가 필요할 때만 `commands:` 에 같은 이름으로 적습니다).

#### 2. 그림으로 보면

```
          ship
  PLACED ------> SHIPPED      (끝)
     |
     |  cancel
     +---------> CANCELLED    (끝)
```

- **화살표가 나가지 않는 상태는 끝(최종) 상태**입니다. 위 예에서 `SHIPPED` 와 `CANCELLED` 에서는
  어떤 명령도 받지 않습니다. 예를 들어 배송된 주문에 `cancel` 을 보내면 409 (지금 상태와 충돌):
  `PurchaseOrder cannot cancel when status is SHIPPED; it must be [PLACED]` (Kotlin: `... it must be PLACED`)
- SHIPPED 다음 단계가 필요하면 enum 에 상태를 더하고 명령 한 줄을 더합니다:

```yaml
    enum:
      PLACED:    PLC, Placed
      SHIPPED:   SHP, Shipped
      DELIVERED: DLV, Delivered      # 추가
      CANCELLED: CAN, Cancelled
  ...
    states:
      status:
        initial: PLACED
        ship:    PLACED -> SHIPPED
        deliver: SHIPPED -> DELIVERED          # SHIPPED 에서 나가는 길
        cancel:  PLACED, SHIPPED -> CANCELLED  # 시작 상태가 여럿이면 쉼표
```

- 생성된 `XxxBase` 클래스의 주석에도 이 그림이 글로 남습니다 (DSL 을 열지 않아도 읽을 수 있게):

```java
/**
 * Moves status to the next state, or refuses: the command was given in a state it does not start in.
 *
 * Lifecycle of status (OrderStatus), from the DSL's states:
 *   start:  PLACED
 *   ship:   PLACED -> SHIPPED
 *   cancel: PLACED -> CANCELLED
 *   end:    SHIPPED, CANCELLED - no command leaves them
 */
```

  enum 에 있지만 어떤 명령으로도 갈 수 없는 상태가 있으면 `unused: ... - no command moves a row there`
  줄이 붙습니다 (데이터 이관 등으로만 들어오는 상태인지 확인하세요).

#### 3. 생성되는 것

| 생성물 | 내용 |
|---|---|
| `private OrderStatus status = OrderStatus.PLACED` | 시작 상태. `initial` 이 없으면 새 행의 상태는 비어 있고(null), 어떤 명령도 통과하지 못합니다 |
| `PurchaseOrderBase.ship()` | 지금 상태 확인 -> 이동 -> `raiseShipped()` (도착 상태와 같은 이름의 `@event` 가 있을 때). 시작 상태가 아니면 **409** |
| `PurchaseOrderBase.canShip()` | 지금 이 명령을 할 수 있는지 (`status == PLACED`) |
| `commands:` 항목, 엔드포인트, 유스케이스, 서비스 | `commands:` 와 같음 (`POST /{id}/ship`) |
| TypeScript `PurchaseOrderApi.canShip(dto)` | 화면에서 "배송" 버튼을 보일지 정할 때 |
| DTO 의 `status` | **읽기 전용**. 생성·수정 요청에 `"status": "SHP"` 를 넣어도 무시됩니다 - 상태는 명령으로만 바뀝니다 |

#### 4. 이동에 일을 더 하고 싶을 때

이동 자체는 생성 코드가 하고, 더 할 일(배송 번호 기록 등)은 행위 클래스에서 override 합니다. 엔티티의 필드와 같은 이름·같은 타입의 명령 파라미터(필드 `rejectReason` 옆의 `reject: rejectReason: string(500)!`)는 3.0.261117-rc17 부터 이동이 직접 저장합니다. 단 `@password`·`@writeonly`·`@nooutput` 필드는 예외입니다: 그 이름의 파라미터(탈퇴할 때 확인용으로 받는 `password` 등)는 이동이 저장하지 않으므로, 비밀번호가 해시 없이 받은 그대로 저장되지 않습니다. 새 비밀번호를 정하는 명령은 직접 작성한 코드에서 `PasswordHasher` 로 해시해 저장합니다. 그 밖의 파라미터와 이 파라미터는 이동이 저장하지 않는다고 빌드가 경고합니다:

```java
public class PurchaseOrder extends PurchaseOrderBase {
    @Override
    public void ship() {
        // 이동 전에 확인할 것이 있으면 여기서
        super.ship();               // 상태 확인 + 이동 + 이벤트
        // 이동 후에 할 일
    }
}
```

#### 5. 상태 필드가 여러 개일 때 (한 명령이 여러 생명주기를 바꾸는 경우)

주문 상태와 결제 상태처럼 **enum 필드가 둘 이상**이면 `states:` 아래에 필드마다 생명주기를 따로 씁니다.
각 생명주기는 독립적으로 움직이고, **같은 명령 이름이 두 생명주기에 있으면 그 명령은 둘을 함께 바꿉니다.**

```yaml
enumeration:
  ShipmentStatus:
    fields:
      code:  string(3) @code
      label: string(20)
    enum:
      READY:     RDY, Ready
      SENT:      SNT, Sent
      CANCELLED: CAN, Cancelled
  FeeStatus:
    fields:
      code:  string(3) @code
      label: string(20)
    enum:
      DUE:      DUE, Due
      PAID:     PAD, Paid
      REFUNDED: REF, Refunded

entity:
  Shipment:
    meta: entity @root @expose(20) @event(Sent, Cancelled, Refunded)
    fields:
      shipmentId: string(36) @id @genid
      status:     ShipmentStatus
      fee:        FeeStatus
    states:
      status:                       # 생명주기 1: 배송
        initial: READY
        send:    READY -> SENT
        cancel:  READY -> CANCELLED
      fee:                          # 생명주기 2: 배송비
        initial: DUE
        pay:     DUE -> PAID
        cancel:  PAID -> REFUNDED   # 같은 명령 cancel: 두 생명주기를 함께 바꿈
```

| 명령 | 바꾸는 필드 | 할 수 있는 때 (`canX()`) |
|---|---|---|
| `send()` | `status` 만 | `status == READY` |
| `pay()` | `fee` 만 | `fee == DUE` |
| `cancel()` | `status` **와** `fee` | `status == READY` **이고** `fee == PAID` |

생성되는 `cancel()`:

```java
public void cancel() {
    requireStatus("cancel", ShipmentStatus.READY);   // 1) 모든 생명주기를 먼저 확인
    requireFee("cancel", FeeStatus.PAID);
    this.status = ShipmentStatus.CANCELLED;          // 2) 모두 통과해야 함께 이동
    this.fee = FeeStatus.REFUNDED;
    raiseCancelled();                                // 3) 도착 상태마다 같은 이름의 @event 발행
    raiseRefunded();
}
```

- **모두 아니면 아무것도**: 하나라도 시작 상태가 아니면 거부하고(409) **어느 필드도 바뀌지 않습니다.**
  예) 배송비를 안 낸(`DUE`) 배송을 취소하면 `Shipment cannot cancel when fee is DUE; it must be [PAID]`,
  `status` 는 `READY` 그대로.
- TypeScript `ShipmentApi.canCancel(dto)` 도 두 조건을 모두 봅니다.
- 생성 클래스의 생명주기 주석에 `cancel: READY -> CANCELLED  (with fee)` 처럼 함께 바뀌는 필드가 표시됩니다.
- 두 생명주기 중 하나라도 잘못되면(enum 에 없는 상태 등) 그 명령은 생성되지 않고 추상 메서드로 남습니다.

**이 문법으로 안 되는 것** (행위 클래스에서 override 로 씁니다):
- "배송비를 냈으면 환불, 안 냈으면 그대로 두고 취소" 처럼 **한 생명주기 안에서 상태에 따라 도착 상태가 다른 경우**
  (`PAID -> REFUNDED` 와 `DUE -> DUE` 를 한 명령에). 이런 때는 `fee` 쪽 `cancel` 을 빼고, `Shipment` 에서
  `cancel()` 을 override 해서 `super.cancel()` 뒤에 `fee` 를 직접 처리합니다.
- 다른 애그리거트의 상태를 함께 바꾸는 것 (예: 주문 취소 시 재고 복원) - 애그리거트 하나 안의 규칙만 씁니다.
  그런 흐름은 도메인 이벤트(`@event`)를 받아 처리합니다.

#### 6. 지울 수 있는 상태 (`delete:`)

생명주기에 `delete:` 를 적으면 **그 상태일 때만** 행을 지울 수 있습니다. `delete` 는 명령이 아니라 상태 목록입니다
(`POST /{id}/delete` 같은 엔드포인트는 생기지 않음).

```yaml
    states:
      status:
        initial: PLACED
        ship:    PLACED -> SHIPPED
        cancel:  PLACED -> CANCELLED
        delete:  CANCELLED          # 취소된 주문만 지울 수 있음 (여러 개면 CANCELLED, LOST 또는 [CANCELLED, LOST])
```

| 생성물 | 내용 |
|---|---|
| `PurchaseOrderBase.canDelete()` | 지금 지울 수 있는지 (`status == CANCELLED`) |
| `PurchaseOrderBase.checkDeletable()` | 다른 상태면 **409** (`state.PurchaseOrder.status.delete`), 행은 그대로. JPA `@PreRemove` 로 불리므로 id 로 삭제·조건 삭제·cascade 등 **모든 삭제 경로**에 걸림 |
| TypeScript `canDelete(dto)` | 삭제 버튼 표시용, 같은 조건 |

Pet Store 에서 (`ShopFlowTest.onlyACancelledOrderIsDeleted`):

```http
DELETE /api/petstore/purchaseOrder/{배송된 주문}
HTTP/1.1 409
{ "code": "state.PurchaseOrder.status.delete",
  "detail": "PurchaseOrder cannot be deleted when Order status is SHIPPED; it must be [CANCELLED]" }
```

- 상태 필드가 여러 개면 **모두** 허용 상태여야 지워집니다 (`canDelete()` 는 AND). 예) 티켓은 `status: CLOSED` 이고
  `billing: UNBILLED, VOID` 일 때만 (Kotlin 샘플 `ticket.yml`).
- `delete:` 가 없으면 삭제는 생명주기와 무관합니다 (예전과 같음). `delete: []` 는 어떤 상태에서도 지울 수 없음입니다.
  누가 지울 수 있는지는 `@access(delete=admin)` 이 정합니다.
- `delete` 는 이제 생명주기의 예약어입니다 (예전에 `delete: A -> B` 를 명령으로 쓰던 모델은 이름을 바꾸세요 - 경고가 나옴).
- 행위 클래스가 있는(나뉜) 루트에서, 그리고 layered 에서는 CoreService 에서 생성됩니다(9.). ddd·hexagonal 의
  `@editable` 루트는 나뉘지 않으므로 DSL 경고 후 검사 없음.
- JPA 콜백이므로 JPQL 일괄 삭제(`DELETE FROM ...`), 네이티브 SQL, DB 의 `ON DELETE CASCADE` 는 거치지 않습니다.
- 루트에 불변식(`@invariant`, `@min` 등)이 있으면 JPA 가 클래스당 `@PreRemove` 하나만 허용하므로 검사가
  불변식 쪽 `markBeingRemoved()` 안에서 먼저 불립니다. 동작은 같습니다.

#### 7. 상태에 들어간 시각 (`@stamp`)
> **동작:** ddd, hexagonal; layered 는 3.1 부터 (CoreService 의 명령이 기록 - 9.) · **안 됨:** ddd·hexagonal 의 `@editable`
> 루트 (경고)

"언제 발송됐나", "언제 취소됐나" - 시간 필드에 상태 이름을 적으면, 행을 그 상태로 옮기는 명령이
시각을 기록합니다. Since: 3.0 (3.0.261106-rc11)

```yaml
    fields:
      status:      ShipmentStatus
      fee:         FeeStatus
      sentAt:      timestamp @stamp(SENT)          # send 가 기록
      cancelledAt: datetime @stamp(CANCELLED)
      refundedOn:  date @stamp(fee.REFUNDED)       # 생명주기 필드 이름, 그다음 상태
    states:
      status:
        initial: READY
        send:    READY -> SENT
        cancel:  READY -> CANCELLED
      fee:
        initial: DUE
        pay:     DUE -> PAID
        cancel:  PAID -> REFUNDED
```

생성 결과 (`ShipmentBase`, `elasticore-template-ddd` 에서):

```java
public void send() {
    moveStatus("send", ShipmentStatus.SENT, ShipmentStatus.READY);
    this.sentAt = java.time.Instant.now();
    raiseSent();
}

public void cancel() {
    requireStatus("cancel", ShipmentStatus.READY);
    requireFee("cancel", FeeStatus.PAID);
    this.status = ShipmentStatus.CANCELLED;
    this.cancelledAt = java.time.LocalDateTime.now();
    this.fee = FeeStatus.REFUNDED;
    this.refundedOn = java.time.LocalDate.now();
    raiseCancelled();
    raiseRefunded();
}
```

- **명령이 아니라 상태 기준**: 어느 명령으로 그 상태가 되든 기록합니다 (`close` 로 닫든 `cancel` 로 닫든 -
  Kotlin 샘플 `ticket.yml`). 같은 상태에 다시 들어가면 새 시각으로 바뀝니다. 필드는 마지막에 들어간 시각입니다.
- **어느 생명주기인가**: 그 상태를 가진 생명주기가 하나면 상태 이름만 씁니다. 둘이면(두 enum 에 모두 `CANCELLED`)
  필드 이름을 앞에 씁니다: `@stamp(status.CANCELLED)`.
- **상태 여러 개**: `@stamp(CANCELLED, LOST)` 는 둘 중 들어간 상태의 시각을 기록합니다.
- **타입**: `timestamp` -> `Instant.now()`, `datetime` -> `LocalDateTime.now()`, `date` -> `LocalDate.now()`.
- **읽기 전용**: 상태 필드처럼 요청으로 쓸 수 없습니다. 생성·수정 요청의 `"sentAt": "2000-01-01T00:00:00Z"` 는 무시되고,
  TypeScript 필드 메타데이터도 `readOnly: true` 입니다.
- **거절된 명령은 기록하지 않음**: 모든 검사를 통과한 뒤, 이동과 함께 씁니다.
- JPA 와 MyBatis 모두 (`ddd-mybatis-springboot`, `hexagonal-mybatis-springboot`): 엔티티의 명령 안에 있는 줄이고,
  어댑터의 UPDATE 가 저장합니다. Java 와 Kotlin.
- 행을 만든 시각은 stamp 가 아닙니다: 시작 상태는 어떤 명령으로도 들어가지 않습니다. `createdAt: timestamp @default(now)` 를 쓰세요.
- 생명주기의 나머지가 생성되는 곳에서 생성됩니다: 행위 클래스가 있는(나뉜) 루트, 그리고 layered 에서는 CoreService 의
  명령(9.). ddd·hexagonal 의 `@editable` 루트에서는 경고가 나고 필드는 보통의(쓸 수 있는) 필드로 남습니다.
- **상속 필드**: `@abstract` 부모의 `@stamp` 는 그 부모를 `@extend` 하는 나뉜 루트마다, 그 루트의 생명주기로 기록됩니다.
- **쓸 수 없는 `@stamp` 는 빌드를 멈춥니다** (나뉜 루트에서, 아래 표). 이유도 함께 나옵니다: 필드가 생명주기의 것이라,
  빼 버리면 아무것도 쓰지 않는 컬럼이 되기 때문입니다.

| 쓰임 | YAML |
|---|---|
| 발송·배송 완료 시각 | `shippedAt: timestamp @stamp(SHIPPED)`, `deliveredAt: timestamp @stamp(DELIVERED)` |
| 문서 결재일 | `approvedOn: date @stamp(APPROVED)` |
| 어떻게 닫혔든 티켓이 닫힌 시각 | `closedAt: timestamp @stamp(CLOSED, CANCELLED)` |

#### 8. 빌드 경고 (생명주기가 빠지는 경우)

| 경고 | 원인 | 결과 |
|---|---|---|
| `states.status names SHIPED, which OrderStatus does not have (it has PLACED, SHIPPED, CANCELLED)` | enum 에 없는 상태 이름 (오타, 코드값 `SHP` 사용 등) | 생명주기 생략. 명령은 추상 메서드로 남음 |
| `states names status, which PurchaseOrder has no field for` | `states:` 아래 키가 필드 이름이 아님 (타입 이름을 쓴 경우 등) | 생명주기 생략 |
| `states names status, which is not an enum of the model` | 필드 타입이 enum 이 아님 (`string` 등) | 생명주기 생략 |
| `states.status.ship: '...' is not FROM -> TO` | `->` 가 없음 | 그 이동만 생략 |
| `states.status.delete: '...' is not a list of states` | `delete:` 에 `->` 를 쓰거나 비움 | 삭제 검사 생략 |
| `has @default and states.status.initial` | 상태 필드에 `@default` 도 있음 | `initial` 이 이김 |
| `still has the stub that throws` | 예전에 만든 행위 클래스에 예외를 던지는 틀이 남아 이동을 덮음 | 틀을 지우세요 |
| `@stamp names SENTT, which no lifecycle of Shipment has` | 엔티티의 어느 생명주기에도 없는 상태 (오타, 코드값) | **빌드 실패** |
| `@stamp names CANCELLED, which status and fee both have` | 두 생명주기에 같은 상태가 있음 | **빌드 실패** - `@stamp(status.CANCELLED)` 로 쓰세요 |
| `@stamp names READY, which no move of states.status enters` | 시작 상태뿐이거나 어떤 명령도 가지 않는 상태 | **빌드 실패** - 만든 시각은 `@default(now)` |
| `@stamp is String, not a time` | 필드가 `date`, `datetime`, `timestamp` 가 아님 | **빌드 실패** |
| `@stamp: written only for a root with a behaviour class` | `@editable` 루트 (ddd, hexagonal) | 기록 안 함. 필드는 쓸 수 있는 채로 |
| `commands: gives it parameters - a command with parameters is written for architecture = 'ddd' or 'hexagonal' only` | layered: `commands:` 가 이동에 파라미터를 줌 | 그 이동은 생성 안 함 (엔드포인트·검사 없음); 나머지는 생성 |
| `has no service to write them in (@expose or @service)` | layered: 엔티티에 CoreService 가 없음 | 초기 상태만 |
| `is @readonly, and no command changes it` | layered: `@readonly` 엔티티 | 초기 상태만 |
| `a command names its row by a single key` | layered: 복합 키 | 초기 상태만 |
| `has no states:; it is stamped only by an entity that extends` | layered: `states:` 가 없는 엔티티의 `@stamp` | 그것을 `@extend` 하고 그 상태로 옮기는 엔티티만 기록 |

경고는 `elcore3` 출력 끝의 `[elcore3] DSL validation warnings:` 아래에 모여 나옵니다. 빌드는 멈추지 않으므로
생성 후 이 목록을 꼭 확인하세요. 경고마다 위치가 앞에 붙습니다(3.1): `src/main/resources/blueprint/shop/order.yml:42: [shop] ...`,
프로젝트 기준 경로와 줄 번호입니다. 여러 줄에 걸친 경고나 줄이 확실하지 않은 경고에는 붙지 않습니다.
생명주기가 빠지면 명령이 추상 메서드로 돌아가고, 행위 클래스에는 예외를 던지는 틀이 다시 들어갑니다(고친 클래스에는 병합):
프로젝트는 빌드되고, 생명주기를 고치거나 규칙을 쓸 때까지 그 명령은 500 입니다.
병합이 닿지 않는 행위 클래스(`KEPT(yours ...)`, `SKIP(user-owned)`, `merge = false`)는 틀을 받지 않고, 빠진 메서드를 컴파일러가 알려 줍니다.

#### 9. layered 에서: CoreService 의 생명주기
> **동작:** layered 는 3.1 부터 - JPA, MyBatis, MongoDB; Java, Kotlin · **안 됨:** `commands:` 가 파라미터를 준 이동 (경고)

많은 팀이 일부러 layered 를 씁니다: 컨트롤러, 서비스, 리포지토리, 그리고 평범한 데이터인 엔티티. 같은 `states:` 가
그런 팀이 규칙을 찾는 곳인 **CoreService** 에 쓰입니다 - 행위 클래스도, 새 DSL 단어도 없습니다. `states:` 를 쓰는 것이
켜는 방법입니다: `states:` 가 없는 layered 엔티티는 전과 같은 것을 생성합니다.

```yaml
Device:
  meta: entity @root @expose(20) @access(read=user, create=user, update=user, approve=admin)
  fields:
    deviceId:   long @id @sequence
    status:     DeviceStatus
    approvedAt: timestamp @stamp(APPROVED)
  states:
    status:
      initial: REQUESTED
      approve: REQUESTED -> APPROVED
      revoke:  REQUESTED, APPROVED -> REVOKED
      delete:  REVOKED
```

| 생성되는 것 | 내용 |
|---|---|
| `private DeviceStatus status = DeviceStatus.REQUESTED` | 시작 상태, 엔티티에 |
| `DeviceCoreService.approve(deviceId)` | 읽기 (404) -> `accessWrite(entity, "approve")` -> `requireStatus(...)` (409 `state.Device.status.approve`) -> 이동 -> `@stamp` 시각 -> `onApprove(entity)` -> 저장, 한 트랜잭션 |
| `protected void onApprove(Device entity)` | 비어 있음. 할 일이 더 있으면 `DeviceService`(개발자 것)에서 재정의: 이동 뒤, 저장 전에 불리고, 여기서 던지면 명령이 거절됩니다 - 아무것도 저장되지 않음 |
| `POST /api/{domain}/device/{deviceId}/approve` | 컨트롤러 메서드 (새 엔드포인트처럼, 고친 컨트롤러에도 더해짐) |
| `checkDeletable(entity)` | `delete:` - id 로, 키로(`POST /delete`), 검색으로 지우기 전에 409 `state.Device.status.delete`: 검색이 찾은 행은 하나라도 지우기 전에 모두 검사 |
| DTO 의 `status`, `approvedAt` | **읽기 전용**: 생성·수정 요청이 보내도 그대로 남습니다 (`@JsonProperty(READ_ONLY)`, 매퍼도 쓰지 않음). 그래서 어떤 수정도 이동을 건너뛰지 못합니다 |
| TypeScript `canApprove(dto)`, `approve(deviceId)`, `canDelete(dto)` | ddd 와 같음; `DeviceFields` 에서 stamp 와 상태는 `readOnly: true` |
| `GET /schema/info` (`schemaInfo: model`) | `actions` 에 `approve` 와 `delete` 가 `["state"]` 로, ddd 와 같이 |

생성 결과 (`DeviceCoreService`, JPA Java):

```java
@Transactional
public DeviceDTO approve(Long deviceId) {
    Device entity = helper.getDevice().findById(deviceId)
            .orElseThrow(() -> new EntityNotFoundException("Device " + deviceId + " not found"));
    accessWrite(entity, "approve");
    try {
        requireStatus(entity, "approve", DeviceStatus.REQUESTED);
        entity.setStatus(DeviceStatus.APPROVED);
        entity.setApprovedAt(java.time.Instant.now());
        onApprove(entity);
        return PetMapper.toDTO(helper.getDevice().save(entity));
    } catch (RuntimeException refused) {
        throw io.elasticore.springboot3.entity.RefusedWrite.discard(helper.getEntityManager(), entity, refused);
    }
}

/** Called by approve once the Device has moved, before it is saved. Empty; override it in DeviceService. */
protected void onApprove(Device entity) {
}
```

MyBatis 는 서비스의 `write(entity)` 로 저장하고 행을 다시 읽습니다; MongoDB 는 문서를 씁니다 (트랜잭션 없음: 훅이
쓰기 전에 불리므로 거절되면 문서는 그대로). Kotlin 은 같은 것을 `open fun approve(deviceId: Long)` 으로 씁니다.

- **누가 할 수 있나**: `@access(approve=admin)`; `@access` 가 적지 않은 작업은 `*`, 없으면 관리자 - ddd 와 같이
  (`AccessPolicy` 가 모든 작업을 그렇게 읽음). `@access` 가 없으면 검사도 없습니다. 행의 소유자는 수정처럼 비교합니다 (404).
- **ddd 가 받는 모든 형태**: 시작 상태 여러 개(`REQUESTED, APPROVED -> REVOKED`), 생명주기 두 개를 옮기는 명령 하나(어느 것이
  옮기기 전에 모두 검사), `@stamp(field.STATE)`, `@stamp(A, B)`, 그리고 상속한 `@stamp` - 부모를 extend 한 엔티티가
  기록합니다.
- **이동만**: `commands:` 가 파라미터를 준 이동은 생성하지 않고 빌드가 알립니다; 파라미터를 빼거나 그 명령을
  `DeviceService` 에 쓰세요. 이동이 아닌 `commands:` 명령은 전처럼 경고합니다("업무 명령").
- **경고하고 초기 상태만**: 서비스가 없는 엔티티(`@expose` 나 `@service` 없음), `@readonly` 엔티티, 복합 키 (8. 의
  표).
- 수정 경로는 상태를 검사하지 않습니다: 상태를 바꿀 수 없기 때문입니다.
- 순수한 layered 번들에서만: `ddd-*` 나 `hex-*` 룰 세트를 더한 것(`rules = ['ddd-state']`, `[jpa-springboot-kt, ddd-aggregate, ...]`)은 3.1 전과 같은 것을 생성합니다 - 초기 상태만(`ddd-state` 일 때)과 경고.
- ddd 와 hexagonal 은 바뀌지 않습니다: 루트의 생명주기는 행위 클래스에 남고, `@editable` 루트는 경고를 그대로 받습니다.

---

### 업무 지표 (`metrics:`) 와 업무 용어 (`@terms`)

"매출이 무엇인가", "주문 수에 취소도 세나" 는 핵심 도메인 정보인데 코드·SQL·BI 도구마다 따로 정의되면 서로 다른 숫자가
나옵니다. DSL 에 **한 번** 적고, [Apache Ossie](https://github.com/apache/ossie) 시맨틱 모델(`ossie-export`)의 `metrics` 로
내보내면 BI·AI 도구가 같은 정의를 씁니다. 애플리케이션 코드는 생성하지 않습니다 (조회 API 없음).

```yaml
# model/metrics.yml (모델 파일 어디든, 최상위 metrics:)
metrics:
  revenue:         sum(PurchaseOrder.total) where status != CANCELLED @terms(sales, 매출액) -- 매출 (취소 제외)
  orderCount:      count(PurchaseOrder) where status != CANCELLED -- 주문 수
  averageOrder:    revenue / orderCount @terms(AOV, 객단가) -- 주문 1건 평균 금액
  shippedOrders:   count(PurchaseOrder) where status = SHIPPED -- 배송된 주문 수
  customerCount:   count(Customer) where role = USER -- 고객 수 (관리자 제외)
  ordersPerCustomer: orderCount / customerCount -- 고객 1명당 주문 수 (두 엔티티)
  liveOrders:      count(PurchaseOrder) where status in (PLACED, SHIPPED) -- 적은 상태의 주문 수 (나중에 추가된 상태는 적기 전까지 세지 않음)
  otherOrders:     count(PurchaseOrder) where status not in (CANCELLED) -- 그 밖의 상태인 주문 수
  finishedOrders:  count(PurchaseOrder) where status = SHIPPED or status = CANCELLED -- 끝난 주문 수
  bigFinished:     count(PurchaseOrder) where (status = SHIPPED or status = CANCELLED) and total > 100 -- 100 을 넘는 끝난 주문 수
  unfinished:      count(PurchaseOrder) where not (status = SHIPPED or status = CANCELLED) -- 끝나지 않은 주문 수
  buyers:          count(distinct PurchaseOrder.customerId) -- 주문한 고객 수
  keptBuyers:      count(distinct PurchaseOrder.customerId) where status != CANCELLED -- 취소되지 않은 주문이 있는 고객 수
```

| 쓰는 법 | 뜻 | Ossie SQL |
|---|---|---|
| `sum(엔티티.필드)` / `avg` / `min` / `max` | 한 엔티티의 필드 집계 | `SUM(total)` |
| `count(엔티티)` / `count(엔티티.필드)` | 행 수 / 값 있는 행 수 | `COUNT(order_id)` (키 컬럼, null 이 없음) / `COUNT(total)` |
| `count(distinct 엔티티.필드)` | 서로 다른 값의 수 (null 제외). `distinct` 는 `count` 에만, 필드와 함께 씁니다. `sum(distinct …)` 은 거부 | `COUNT(DISTINCT customer_id)`, `where` 가 있으면 `COUNT(DISTINCT CASE WHEN … THEN customer_id END)` |
| `… where 필드 != 값 and 필드 >= 값` | 조건 (`=`, `!=`, `<`, `<=`, `>`, `>=`). `and` 로 이음 | `SUM(CASE WHEN … THEN … END)` |
| `… where 필드 in (A, B)` / `not in (A, B)` | 값 목록. 값 하나하나를 단일 값과 똑같이 읽음 | `status IN ('PLC', 'SHP')` |
| `… where a = 1 or b = 2`, `(a = 1 or b = 2) and c = 3`, `not (a = 1)` | `or`. SQL 처럼 `and` 가 먼저 묶임. 괄호로 묶고, `not` 은 괄호 앞에 씀 | `(… OR …) AND …`, `NOT (…)` |
| 값 | 숫자, `'글자'`(안의 `'` 는 `''`), `true`/`false`, **enum 상수 이름** (저장된 값으로 바뀜: `@db` 코드 `'CAN'`, `@jpa:Enumerated(STRING)` 면 이름, 둘 다 없으면 순번 `2`) | |
| `지표A / 지표B` (`+ - * /`) | 앞에서 선언한 지표끼리 계산. 나누기는 0 으로 나누지 않고, 개수 / 개수는 소수로 | 엔티티 하나면 `(…) / NULLIF((…), 0)`, 둘이면 `AGG(PurchaseOrder.revenue) / NULLIF(AGG(Customer.customerCount), 0)` |
| `@terms(sales, 매출액)` | 업무 용어·동의어 | `ai_context.synonyms` |
| `-- 매출` | 설명 | `description` |

- 데이터 타입: `count` 는 `Integer`, `sum`·`min`·`max` 는 그 필드의 타입, `avg`·나누기는 `Decimal`(`Float` 필드면 `Float`),
  `+ - *` 는 둘 다 `Integer` 면 `Integer`, 아니면 `Decimal`. `sum`·`avg` 는 숫자 필드에만.
- SQL 과 같이 `!=`, `not in`, `not (…)` 은 필드가 null 인 행을 세지 않습니다. `status` 가 null 일 수 있으면 위의 `unfinished` 는 `finishedOrders` 의 나머지가 아닙니다.
- 줄에 ` #` 나 `: ` 가 들어가면 YAML 이 줄을 자르거나 파일을 못 읽으므로 줄 전체를 따옴표로 감쌉니다:
  `ratio: "shippedOrders / orderCount -- 배송 비율: 배송 / 전체"`.
- 엔티티 하나의 지표는 - 그 엔티티의 지표끼리 계산한 것도 - 그 엔티티의 dataset 에 들어가고, 표처럼 컬럼을 이름만으로 부릅니다:
  BI·AI 도구는 `PurchaseOrder.revenue` 로 부릅니다. 두 엔티티의 지표를 계산하는 지표(`orderCount / customerCount`)는 모델의
  `metrics` 에 들어가고, 각 지표를 그 이름으로 읽습니다(`AGG(PurchaseOrder.orderCount)`). 주문 수의 정의는 한 곳에만 남습니다. 룰 가이드 "지표가 들어가는 곳" 참고.
- `AGG(…)` 는 3.1.0-rc6 부터입니다. 그 전에는 두 지표의 식을 통째로 되풀이했습니다. 숫자는 같습니다.
- 못 읽는 줄(없는 엔티티·필드, enum 에 없는 상수, 뒤에 선언된 지표, enum 이 아닌 필드에 따옴표 없는 값, 짝이 맞지 않는 괄호, 빈 `in ()`, 한쪽이 빈 `or`·`and`, `sum(distinct …)`)은 생성할 때
  `[ossie] [도메인] metric 이름: … ; it is left out.` 경고 후 빠집니다 - 추측해서 내보내지 않습니다. 엔티티 하나의 지표가 그 엔티티의
  컬럼과 대소문자 구분 없이 같은 이름(`total`, `Status`)이어도 마찬가지입니다: 지표 이름을 바꾸세요.
- **한 엔티티 안에서만** 셉니다. "취소되지 않은 주문의 팔린 수량" 처럼 다른 엔티티의 조건(주문 줄 → 주문 상태)이 필요한 지표는
  아직 쓸 수 없습니다 - 억지로 쓰면 취소분까지 세게 되므로 넣지 마세요.
- 기간(월별 매출)은 지표에 넣지 않습니다. 시간 축은 BI 도구가 날짜 필드(`orderDate`, Ossie 의 time dimension)로 나눕니다.

`@terms` 는 엔티티 meta·필드·지표에 붙여 업무에서 부르는 이름과 동의어를 적습니다. 코드 생성에는 영향이 없고 Ossie 의
`ai_context.synonyms` 로 나갑니다 - "지난달 구매 금액" 이라고 물으면 AI 가 `PurchaseOrder` 와 `revenue` 를 찾게:

```yaml
PurchaseOrder:
  meta: entity @root @expose(20) @terms(order, purchase, 구매) -- 주문
Item:
  meta: entity @root @editable @terms(pet, 반려동물) -- 판매 품목
  fields:
    unitCost: money(10.2)! @terms(price, 가격)
```

검증: Pet Store `MetricsTest` 가 주문을 접수·배송·취소한 뒤, 내보낸 지표 SQL 을 실제 DB 에서 실행한 값과 엔티티로 직접 계산한 값
(매출·주문 수·객단가·배송·취소·고객 수)이 같은지 확인합니다.

### 권한·소유·자격 증명·파생 값 - 어노테이션 요약

| 어디에 | 어노테이션 | 뜻 |
|---|---|---|
| 엔티티 meta | `@access(read=owner, create=user, ship=admin)` | 연산별 허용 수준 (public/user/owner/admin/none, 또는 역할 이름; `\|` 어느 하나, `&` 둘 다 - `read=owner\|MANAGER`; 안 적으면 admin) |
| 엔티티 meta | `@owner(customerId)` | 행의 주인을 담는 필드 |
| 엔티티 meta | `@signin` | 로그인 API: `me()`, 컨트롤러의 `signin`·`signout`·`me`, TypeScript `signIn`·`signOut`·`me`. `@login`·`@password`·`@expose`, 키 하나, 본인·관리자만 수정(`update=owner` + 키의 `@owner`, 또는 `update=admin`), 요청이 정하는 키면 삭제도 본인·관리자만, 애플리케이션에 하나일 때만 - 아니면 DSL 경고. 로그인 컬럼 unique 는 `@signin` 만으로 (거절되어도) |
| 엔티티 meta | `@signin(refresh=request)` | 세션이 행을 따라감: 로그인한 요청마다 먼저 `me()` 로 행을 다시 읽어, 없으면(또는 `@deleted`) 세션을 끝내고 바뀐 역할은 세션에 넣음 |
| 엔티티 meta | `@signin(refresh=password)` | `refresh=request` 의 전부에 더해, 비밀번호가 바뀌기 전에 열린 세션은 끝남: 세션은 해시의 스탬프를 가지고, 같은 한 번의 읽기에서 비교. 자기 비밀번호를 바꾼 세션은 유지. 2.x 호환 출력에는 없음 (빌드가 멈춤) |
| 필드 | `@access(admin)` | 관리자만 쓰는 필드 |
| 필드 | `@password` | 해시로만 저장, 응답·검색에 없음 |
| 필드 | `@safe(basic)` / `@safe(relaxed)` | `html` 필드에: 쓸 때마다 거르는 jsoup 허용 목록 (없으면 basic) |
| 필드 | `@plain(contentText)` | `html` 필드에: 태그를 뺀 텍스트를 담는 긴 문자열 필드, 요청은 쓰지 못함 |
| 필드 | `@encrypt` / `@encrypt(digits)` | 컬럼에 암호화해 저장하는 문자열 (AES-256-GCM, `v1:...`), API 에는 원래 값; `@search(eq)` 와 함께면 앞뒤 공백을 뺀 값의 - `(digits)` 면 숫자만의 - 블라인드 인덱스(`phone_bidx`)로 찾음. 같음만 - like, 범위, in 은 빌드 중단. 값 객체(`@embeddable`)의 필드도 암호화해 저장하고 검색하지 않음 (검색하면 빌드 중단). 키: `elasticore.crypto.*` (어노테이션 가이드, env 가이드). 회사 암호화(3.1.0): `policy=name` 은 그 이름의 Spring `TextEncryptor` 빈, 키를 두지 않으면 하나뿐인 빈; `length=400` 은 컬럼 길이. JPA, Kotlin, MyBatis; MongoDB 는 아님 |
| 필드 | `@login` | `@password` 와 함께 `authenticate(login, password)` 생성. 유일해야 함 (`@signin` 이면 자동, 아니면 `@unique` - 없으면 DSL 경고) |
| 필드 | `@role` | `@signin` 의 로그인이 세션에 넣는 역할 (없으면 `role` 필드). `@access(admin)` 인 enum·문자열만 - 아니면 역할 없이 로그인하고 DSL 경고 |
| 필드 | `@snapshot(item.unitCost)` | 참조한 행의 값을 한 번 복사 |
| 필드 | `@compute(unitCost * quantity)`, `@compute(sum(lines.subTotal))` | 저장할 때마다 계산 |
| 필드 | `@stamp(SHIPPED)` | 생명주기가 그 상태에 마지막으로 들어간 시각 (`states:` 의 "상태에 들어간 시각") |
| 필드 | `@deleted` | 삭제가 행을 남기고 여기에 시각을 씀. 어떤 조회도 다시 찾지 않음 (`elasticore-annotation-guide.md` 의 "@deleted") |
| 참조 | `@onDelete(cascade\|restrict\|setNull)` | 서비스로 행을 지울 때 그 행을 가리키는 행들: 함께 지움, 삭제 거절(409 `restricted`), 참조를 비움 (`elasticore-annotation-guide.md` 의 "@onDelete") |
| 필드 | `@count(Comment.post[, status == VISIBLE])` | 이 행을 가리키는 다른 엔티티 행의 수. 그 엔티티의 서비스가 쓸 때마다 유지 (`elasticore-annotation-guide.md` 의 "@count") |

상세: `elasticore-annotation-guide.md` 의 "@access / @owner", "@password / @login", "@snapshot / @compute".

## 3. 필드 타입

### 값 타입 한눈에 (DSL → Java → JSON → TypeScript → Apache Ossie)

필드 타입으로 쓸 수 있는 값 타입 전부입니다. 각 타입은 생성되는 Java 필드 타입, 요청·응답 JSON 에서의 모양,
TypeScript 타입, 그리고 [Apache Ossie](https://github.com/apache/ossie/blob/main/core-spec/spec.md) 시맨틱 모델로
내보낼 때의 **DataType** 이 정해져 있습니다 (`ossie-export`, 규칙 가이드 참고).
Ossie 의 DataType 은 10개뿐입니다: `String`, `Integer`, `Decimal`, `Float`, `Boolean`, `Date`, `Time`,
`DateTime`(시간대 없음), `DateTimeTz`(한 순간 - 시간대/오프셋 포함), `Opaque`(어휘 밖).

| DSL 타입 | Java 타입 | JSON | TS | Ossie DataType | 비고 |
|---|---|---|---|---|---|
| `string` / `string(n)` | `String` | `"text"` | `string` | `String` | n = 최대 길이, `!` = NOT NULL |
| `text` / `longtext` | `String` | `"text"` | `string` | `String` | `columnDefinition = "TEXT"` / `"LONGTEXT"` |
| `clob` | `String` | `"text"` | `string` | `String` | 행 안의 긴 문자열 (`@JdbcTypeCode(LONG32VARCHAR)`) |
| `html` | `String` | `"<p>text</p>"` | `string` | `String` | 3.0: 쓸 때마다 허용 목록으로 거르는 긴 문자열(`text` 와 같음), `@safe`, `@plain` (annotation guide). TypeScript 메타데이터 `html: true` |
| `json` | `String` | `"{...}"` (문자열) | `string` | `Opaque` | `columnDefinition = "json"` + `@JdbcTypeCode(SqlTypes.JSON)` |
| `int` / `Integer` | `Integer` | `42` | `number` | `Integer` | |
| `long` / `Long` | `Long` | `42` | `number` | `Integer` | |
| `biginteger` | `BigInteger` | `123456789012345678901` | `number` | `Integer` | |
| `quantity` | `Quantity` | `5` | `number` | `Integer` | 3.0 값 타입: 음수 없는 개수 (아래) |
| `decimal` / `decimal(p.s)` | `BigDecimal` | `12.34` | `number` | `Decimal` | `bigdecimal` 와 같음. `(p.s)` = precision, scale |
| `bigdecimal` / `bigdecimal(p.s)` | `BigDecimal` | `12.34` | `number` | `Decimal` | |
| `money` / `money(p.s)` | `Money` | `99.95` | `number` | `Decimal` | 3.0 값 타입: 금액 (아래), 기본 (19,2) |
| `float` / `double` | `Float` / `Double` | `1.5` | `number` | `Float` | 근사값 - 금액에 쓰지 마세요 |
| `boolean` | `Boolean` | `true` | `boolean` | `Boolean` | |
| `date` / `LocalDate` | `LocalDate` | `"2026-10-03"` | `string` | `Date` | DTO 에 `@JsonFormat("yyyy-MM-dd")` |
| `time` / `LocalTime` | `LocalTime` | `"09:30:00"` | `string` | `Time` | |
| `datetime` / `LocalDateTime` | `LocalDateTime` | `"2026-10-03 09:30:00"` | `string` | `DateTime` | 시간대 없음. DTO 에 `@JsonFormat("yyyy-MM-dd HH:mm:ss")` |
| `timestamp` | `java.time.Instant` | `"2026-10-03T00:30:00Z"` | `string` | `DateTimeTz` | 한 순간. `+09:00` 을 붙여 보내도 같은 순간으로 저장, UTC 로 돌려줌 |
| `blob` | `byte[]` | `"AQID/w=="` (base64) | `string` | `Opaque` | 행 안의 긴 바이트 (`@JdbcTypeCode(LONG32VARBINARY)`) |
| `EnumName` | 그 enum | 코드 (`"PLC"`) | enum | `String` | `@db(code)` 의 값이 저장됨. Ossie 에는 코드와 라벨(과 `label_en` 컬럼)을 `ai_context` 로 |
| `EntityName` | 엔티티 참조 | (식별자 필드) | - | 관계 | `@ManyToOne` 자동. Ossie `relationships` 로 |

- **어느 시간 타입을 쓰나**: 사람이 보는 날짜·시각(영업일, 예약 시각)은 `date`·`datetime`, "언제 일어났나"
  (결제 승인 시각, 이벤트 발생, 감사)는 `timestamp`. 서버·DB 의 시간대가 달라도 `timestamp` 는 같은 순간입니다.
- `datetime` 의 JSON 은 ISO 형식(`T`)이 아니라 `yyyy-MM-dd HH:mm:ss` 입니다 (ElastiCORE DTO 규약).
- **한 필드에 값 여러 개 (JPA)**: `string[]` 과 `int[]` 는 컨버터를 붙여 텍스트 컬럼 하나에 저장합니다:
  `@jpa:Convert(converter=io.elasticore.springboot3.util.StringArrayConverter.class)` (`IntegerArrayConverter`, Kotlin 은 `::class`). 컨버터가 없으면 Hibernate 가 배열 컬럼을 만드는데,
  생성된 스키마에는 그 컬럼이 없고 빌드가 알려 줍니다. `List<string>` 도 그런 컬럼에 저장되고 응답에 실립니다(3.1.0). 배열에는 길이를 적지 않습니다. 문자열에 든 `|` 도 그대로 보존합니다(3.1.0). 저장 형식은 env 가이드 4장의 "배열 컨버터"를 보세요. MyBatis 에서는 빌드가 멈춥니다.
- **표에 없는 타입은 쓰지 않습니다.** 같은 뜻을 이미 표의 타입이 말합니다: `short`·`byte` 는 `int`, `char` 는 `string(1)`,
  `OffsetDateTime`·`ZonedDateTime` 은 `timestamp`, UUID 키는 `string @id @genid` (길이를 주지 않으면 `UUID.randomUUID()`).
- **타입의 괄호와 `!`**: 길이는 0 보다 큰 정수(`string(30)`), 정밀도와 소수 자릿수는 `p.s` 나 `p,s`(`decimal(10.2)`, `money(14,2)`), `!` 는 맨 뒤(`string(30)!`)이며, 그 사이에 공백을 두지 않습니다(`decimal(10,2)`). 3.0 코드(`elcore3`, `elcoreValidate -Pstrict` 는 실패)에서 그 밖의 형태는 필드를 짚는 DSL 경고입니다 - shift 를 누른 채 `1` 을 친 `string(!00)` 은 값을 하나도 받지 못하는 길이 0 의 필수 문자열로 읽혔습니다: `[shop] Product.memo: string(!00) - a ! inside the type is read as "required" and taken out; write it last, as in string(30)!`.
- 위 표의 모든 타입은 `elasticore-template-ddd` 의 `catalog/model/reading.yml` 에서 생성·저장·HTTP 왕복으로
  검증됩니다 (`TypeRoundTripTest`; 쓸 때 걸러지는 `html` 과 `text`(그 `contentText`)는 `board` 의 `BoardHtmlTest`:
  이 모듈은 TEXT 가 없는 Oracle 을 DDL 대상에 두므로 `reading.yml` 에 `text` 필드가 없습니다). 이전 버전에서는 `timestamp`, `clob`, `json`, `blob`, `decimal`(크기 없이)이
  엔티티에 DSL 단어 그대로 쓰여(`private timestamp at;`) 컴파일되지 않았습니다 - 3.0.260925 에서 고쳤습니다.
- 표는 3.0 규칙 엔진(`elcore3`) 기준입니다. 2.x 생성기의 출력은 바뀌지 않았습니다
  (`timestamp` 는 2.x 에서도 `Instant`). `clob`·`blob` 은 PostgreSQL 에서 text·bytea, Oracle 에서 clob·blob 으로 행 안에 저장됩니다 - `@Lob` 이 아닙니다 (3.0.261116-rc16 전에는 `@Lob` 이라 PostgreSQL 에 번호만 남았음).

### 값 타입 (Value) - 3.0

금액과 수량을 원시 타입 대신 **값 객체**로 씁니다. 컬럼과 JSON 모양은 그대로(decimal·integer, 숫자)이고,
그 사이의 코드가 `Money`·`Quantity` 를 다룹니다. 런타임 `io.elasticore.springboot3.domain` 에 있습니다.

| DSL 타입 | Java 타입 | 컬럼 | 비고 |
|---------|----------|------|------|
| `money` / `money(p.s)` | `Money` | `decimal(p,s)` (기본 19,2) | `plus`, `minus`, `times(Quantity/long/BigDecimal)`, `rounded`, `isNegative` … 10 과 10.00 은 같은 금액 |
| `quantity` | `Quantity` | `integer` | 음수가 없음. `minus` 로 모자라면 422 (`not enough`). `plus`, `covers` |

```yaml
SalesOrderLine:
  fields:
    qty: quantity! @min(1)
    unitPrice: money(12.2)! @min(0.01, '단가는 0보다 커야 한다')
    amount: money(14.2)
```

```java
// 행위 클래스에서
line.setAmount(line.getUnitPrice().times(line.getQty()));
total = total.plus(line.getAmount());
stock.setOnHand(stock.getOnHand().minus(qty));   // 모자라면 422
```

- 엔티티에는 `@Convert(converter = Money.JpaConverter.class)` 와 `@Column(precision, scale)` 가 붙습니다.
- `@min`/`@max` 는 BigDecimal 과 같은 `@DecimalMin`/`@Min` 으로 DTO 에 붙고, 런타임이 값 타입용 검증기를
  서비스 로더로 등록합니다 (추가 설정 없음). DDD 루트에서는 저장 시점 검사도 같습니다.
- `@default(0)` 은 `Money.of("0")` / `Quantity.of(0)` 이 됩니다.
- 부호가 있는 변화량(입고 +, 출고 -)은 수량이 아니므로 `int` 로 둡니다.
- 3.0 규칙 엔진(elcore3) 전용입니다. 2.x 생성기에는 변환기가 붙지 않습니다.

### 컬렉션/배열 타입
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 에서 값 컬렉션(`List<String>`, `int[]`, `string[]`), `HashMap` - `mappedBy` 가 있는 엔티티 컬렉션만 (빌드 중단). Kotlin 의 `HashMap` (빌드 중단)

| DSL 타입 | Java 타입 | 비고 |
|---------|----------|------|
| `List<T>` | `List<T>` | Collection |
| `HashMap` | `java.util.HashMap` | Java 전용, 타입 인자 없이 씀. JPA 에서는 생성 DDL 에 컬럼이 없고, 빌드가 그렇다고 알려 줌 |
| `int[]` / `string[]` | Array | 배열 타입 (`Integer[]`, `String[]`). `long[]`·`double[]`·`boolean[]` 은 3.0.261117-rc17 부터 (3.0 규칙 엔진) |

DSL 에는 `Set` 과 `Map` 이 없습니다. 엔티티에 그런 필드가 있으면 빌드가 그 줄에서 멈추고 무엇을 쓸지 알려 줍니다: 집합은 `List<T>`, 맵은 키와 값을 가진 값 객체의 목록. DTO 에서는 필드를 빼고 경고합니다. DTO 에는 Java 클래스를 전체 이름으로 쓸 수 있습니다 (`model: java.util.Map`).

DTO 의 값 목록 필드 - `List<Long>`, `List<String>`, DSL 단어로 `List<long>`, `List<string>` - 는 3.0.261117-rc17 부터 3.0 코드에서 그 값 타입의 `List` 입니다 (Java, Kotlin. TypeScript 는 `number[]`, `string[]`). 2.x 와 2.x 호환 출력은 DTO 에서 빼고, 빌드가 그렇다고 알려 줍니다. 아무도 모르는 타입의 목록(`List<Strng>`)도 경고합니다.

### 참조/기타 타입
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 에서 JDBC 타입이 없는 `Object` (빌드 중단)

| DSL 타입 | Java 타입 | 비고 |
|---------|----------|------|
| `Object` | `Object` | 범용 객체 타입 (Ossie: `Opaque`) |
| `EntityName` | Entity reference | @ManyToOne 자동 적용 (생략 가능) |
| `EnumName` | Enum reference | 열거형 참조 |

---

## 4. DTO 정의

### 기본 구조
```yaml
dto:
  EntityNameDTO:
    meta: dto @template(EntityName)
    fields:
      additionalField: string -- extra field
      excludedField: -- -- removes from template

  EntityNameSrchDTO:
    meta: dto @searchable(entity=EntityName, pageSize=20)
    fields:
      name: string @search(like)
      status: List<Status> @search(in)

  CustomDTO:
    meta: dto
    fields:
      field1: string
      field2: int
```

### Meta 어노테이션
| 어노테이션 | 설명 |
|-----------|------|
| `@template(Entity)` | 엔티티 필드 상속. 다중 가능: `@template(A,B)` |
| `@template(Entity[a, b])` | 엔티티 필드 중 이것만 받음. DTO 에 선언한 필드는 그대로. 다중: `@template(A[a, b], B)` |
| `@searchable(entity=E, pageSize=n)` | 검색 DTO 생성 (Specification 자동 변환). `pageSize` 가 없으면 엔티티 서비스가 검색에 쓰는 `<Entity>SrchDTO` 는 `@expose` 의 페이지 크기, 없으면 20 (3.0 코드) |
| `@jsonview` / `@jsonview(auto)` | JsonView 기반 필드 가시성 제어 활성화 |

### 필드 어노테이션
| 어노테이션 | 설명 |
|-----------|------|
| `@ref(field.path)` | 중첩 엔티티 필드 참조 |
| `@view(cru)`, `@view(create,read)` | 필드를 쓰는 작업 지정 (c=create, u=update, r=read). read가 없으면 어떤 응답에도 나오지 않음. `@jsonview`와 함께 쓸 것 |
| `--` (value) | 템플릿에서 해당 필드 제외 |

### DTO 예시
```yaml
dto:
  ArticleDTO:
    meta: dto @template(Article)
    fields:
      boardName: string @ref(board.name) -- Board name via ref
      boardType: BoardType @ref(board.boardType) -- Board type via ref
      createDate: -- -- Excluded from template

  ArticleSrchDTO:
    meta: dto @searchable(entity=Article, pageSize=50)
    fields:
      title: string @search(like)
      boardType: List<BoardType> @search(in) @ref(board.boardType)
      createDateFrom: date @search(between)
      createDateTo: date @search(between)
```

---

## 5. Enumeration 정의

### 기본 구조
```yaml
enumeration:
  EnumName:
    meta: enum @db(field) @json(field)
    fields:
      field1: type [@annotations]
      field2: type
    enum:
      VALUE1: val1,val2
      VALUE2: val1,val2
```

### Meta 어노테이션
| 어노테이션 | 설명 |
|-----------|------|
| `@db(field)` | DB 저장시 사용할 필드: 문자열, 숫자(`int`, `long`, `decimal(9,4)`), `boolean`. JPA 는 컬럼도 그 타입이고, MyBatis 는 문자열 컬럼이며 문자열로 정렬됩니다. 자릿수 없는 `decimal` 은 소수점 아래 두 자리입니다. 코드가 필드보다 길면 빌드는 모든 코드가 들어가는 타입으로 만들고, 그 타입을 알려 줍니다. DSL 에 그 타입을 쓰세요. 코드는 상수마다 달라야 합니다: 두 상수의 코드가 같으면 둘째로 저장한 행도 첫째로 읽히며, 빌드가 경고합니다 |
| `@json(field)` | JSON 직렬화시 사용할 필드. 숫자는 숫자로 나갑니다(`20`). 상수 이름으로 보내는 JSON 입력도 받으려면: `enumInputByName` (3.0 코드, `elasticore-env-guide.md` 6-8) |

### 필드 어노테이션
| 어노테이션 | 설명 |
|-----------|------|
| `@code` | DB 저장 + JSON 직렬화 필드 (db + json 동시 지정) |
| `@length(n)` | 문자열 길이 |

### Enumeration 예시
```yaml
enumeration:
  BoardType:
    meta: enum @db(code) @json(code)
    fields:
      code: string(2) @length(3)
      name: string(50)
    enum:
      PUBLIC: PB,Public
      PRIVATE: PV,Private
      NOTICE: NT,Notice

  UserStatus:
    meta: enum
    fields:
      status: string(1) @code
      description: string(20)
    enum:
      ACTIVE: A,Active
      INACTIVE: I,Inactive
      SUSPENDED: S,Suspended
```

> **`fields:` 는 상수가 가지는 값을 순서대로 적은 것**이고, 모든 enumeration 에 필요합니다. 없으면 빌드가 멈추고 그렇게 알립니다.
> 값은 줄에 적은 글자 그대로입니다. 숫자도 마찬가지라 `string(2)` 에 `LOW: 01` 을 적으면 `01` 입니다.

> **값은 필드에 맞아야 합니다.** `code: string(2)` 에 `CANCELLED: CXL,Cancelled` 를 적으면 빌드가 멈춥니다. 2.x 생성기는
> `[shop] enum OrderStatus.CANCELLED: field 'code' value 'CXL' (length 3) exceeds max length 2` 라고 하고, `elcore3`(3.0 코드; 3.0.261119 까지는 경고만)는
> 같은 문장 뒤에 `Make field 'code' at least 3 characters long or shorten the value.` 를 붙여 알립니다. 줄에 값을 빠뜨리면 상수 이름이 대신 들어가며, 그렇다고 알립니다: `field 'code' has no value on the line, so the constant's name 'CANCELLED' (length 9) stands in ...`.

### TypeScript 클라이언트에서
> **Works in:** TypeScript client (`elcore3ts`) · **Not in:** 2.x generator (no TypeScript client)

`elcore3ts` 는 enumeration 하나마다 `.ts` 하나를 씁니다: 상수(`@json` 값, 없으면 상수 이름), `xxxOf(value)`,
`XxxLabel` (라벨 컬럼), 그리고 `label_<언어>` 컬럼이 있으면 `XxxLabels` (위). 그 밖의 모든 컬럼 - `@json` 코드,
`@db` 코드, 라벨 컬럼과 그 번역이 아닌 컬럼 - 은 값별로 `XxxColumns` 에 들어갑니다:

```yaml
NotificationKind:
  meta: enum @db(code) @json(code)
  fields:
    code:     string(3) @code
    label:    string(30)
    label_en: string(40)
    mutable:  boolean
  enum:
    COMMENT:  CMT, 내 글에 댓글, Comments on my posts, true
    VERIFIED: VOK, 인증 승인, Verification approved, false
```
```ts
/** The enumeration's other columns, by value. */
export const NotificationKindColumns: Record<NotificationKind, { mutable: boolean }> = {
    [NotificationKind.COMMENT]: { mutable: true },
    [NotificationKind.VERIFIED]: { mutable: false },
};
```

- 화면은 `NotificationKindColumns[value].mutable` 을 읽습니다 - 서버가 `getMutable()` 로 읽는 바로 그 컬럼입니다.
- 타입은 컬럼을 따릅니다: `boolean`; `int`, `long`, `double`, `decimal` 은 `number`; 텍스트, 날짜와 그 밖의 타입은
  `string`. 값은 Java enum 이 받는 그대로입니다: `10L`, `1_000`, `0x10` 은 숫자, 텍스트는 따옴표 안의 것
  (`"say \"hi\""`)이고, 텍스트 컬럼의 `null` 은 Java 처럼 텍스트 `"null"` 입니다.
- `null`, 컬럼 타입이 아닌 값(`TRUE`; `Integer.MAX_VALUE`, `Boolean.TRUE` 같은 Java 상수; 날짜·enumeration 컬럼의 따옴표
  없는 값), 숫자·boolean 컬럼에서 줄이 빠뜨린 값은 `null` 이고 컬럼 타입은 `| null` 을 받습니다(`number | null`).
  `null` 이 아니면 빌드가 경고합니다(`DSL_WARN`). 텍스트 컬럼을 빠뜨리면 Java enum 처럼 상수 이름이 들어갑니다.
- 쉼표가 든 텍스트는 앞 쉼표 바로 뒤에 공백 없이 따옴표로 씁니다: `true,'a, b'` - `true, 'a, b'` 는 값 두 개입니다.
- 그런 컬럼이 없는 enumeration 은 `XxxColumns` 를 받지 않습니다: 그 `.ts` 는 전과 같습니다.

---

## 6. Repository 정의
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 에서 JPQL, `Stream`·`Slice` 반환, `Page` 를 답하는 네이티브 쿼리, 쿼리로 읽히지 않는 이름, 멤버가 있는 layered 루트의 `deleteBy...` (빌드 중단)

엔티티의 Spring Data 리포지터리에 쿼리 메서드를 추가합니다. **키는 엔티티 이름**이고,
메서드는 `methods` **목록**으로 적습니다.

### 기본 구조
```yaml
repository:
  EntityName:                 # 엔티티 이름 (EntityNameRepository 아님)
    methods:
      - id: methodName        # 메서드 이름
        params:               # 파라미터 (이름: DSL 타입)
          paramName: string
        return: ReturnType    # List<Entity>, Optional<Entity>, Entity, Page<Entity>, long ...
        query: "JPQL"         # 생략하면 Spring Data 파생 쿼리 (메서드 이름으로 해석)
        nativeQuery: false    # true 면 Native SQL
        pageable: false       # true 면 마지막 파라미터로 Pageable 추가
```

> **한 행에 값 하나**: 네이티브 쿼리의 결과를 DSL 의 타입 이름으로 적습니다. 하나든 목록이든 같습니다: `return: List<date>`, `List<money>`, `text`.
> `CLOB` 컬럼은 `text` 나 `clob` 으로 적습니다. `string` 은 `VARCHAR` 를 읽습니다. Java 의 JPA 에서는 빌드가 쿼리를 `<id>Values` 로 쓰고, 그 값을 선언한 타입으로
> 바꾸는 메서드를 함께 씁니다. Kotlin 의 JPA 에서는 `date`, `time`, `datetime`, `CLOB` 의 `text` 목록이 호출할 때 실패합니다: JPQL 로 적습니다.
>
> **페이징**: `pageable: true` 는 `nativeQuery: true` 와 함께 써도 `Pageable` 을 추가합니다. `return: Page<...>` 나 `Slice<...>` 만 적어도 같습니다.
> 네이티브 쿼리가 `Page` 를 답하면 빌드가 `countQuery` 도 씁니다. `WITH`, `UNION`, `DISTINCT`, 서브쿼리가 있어도 됩니다. 정렬은 네이티브
> 쿼리에서 **컬럼** 이름으로(`Sort.by("on_hand")`), JPQL 에서 속성 이름으로 합니다. 페이징하는 쿼리에는 `LIMIT`, `OFFSET`, `FETCH`, `TOP` 을 쓰지 않습니다.
> 페이지가 자기 것을 붙입니다(DSL 경고로 알림). MyBatis 는 네이티브 쿼리의 `pageable: true` 를 읽지 않고 경고합니다: SQL 에서 나눕니다.
>
> 네이티브 쿼리를 정렬할 때 **`InvalidDataAccessResourceUsageException` 이 나고 SQL 에 `order by UNION.on_hand` 나 `order by JOIN.on_hand` 가 보이면**:
> Spring Data 가 첫 테이블 바로 뒤의 단어를 별칭으로 읽은 것입니다. `JOIN` 앞에 별칭을 적고(`FROM stock s JOIN ...`), `UNION` 은 서브쿼리에
> 넣습니다(`SELECT * FROM (... UNION ...) u`). 정렬하지 않으면 그대로 동작합니다. 정렬은 `FOR UPDATE` 뒤에도 붙어 오류가 나므로, 이런 쿼리는 `ORDER BY` 를
> SQL 안에 적습니다(Oracle 은 아래 참고). 전체 건수는 잠금 없이 세므로, `SKIP LOCKED` 를 쓰면 다른 트랜잭션이 잡고 있는 행도 건수에 들어갑니다.
>
> **`NonUniqueDiscoveredSqlAliasException: Encountered a duplicated sql alias`**: 엔티티를 답하는 네이티브 쿼리에 이름이 같은 열이 둘 있습니다. 두 테이블에
> 다 `name` 이 있는 `SELECT p.*, c.name` 이 그렇습니다. `c.name AS category_name` 으로 적거나 `p.*` 만 답하게 합니다. 빌드가 경고하지만, `p.*, c.*` 에서는
> 다른 테이블의 열을 몰라 경고하지 못합니다. `ddl.databases` 에 적은 데이터베이스가 거절할 페이지도 경고합니다. Oracle: `ORDER BY` 와
> `FOR UPDATE` 가 함께 있는 쿼리의 모든 페이지, `ORDER BY` 가 없으면 첫 페이지를 뺀 모든 페이지(`ORA-02014`). 키를 한 페이지씩 찾고, 그 키의 행을 따로
> 잠급니다. SQL Server: `ORDER BY` 가 없는 `DISTINCT` 나 `UNION`(호출할 때 정렬하면 괜찮습니다. 오류 145, 104), 그리고 `DISTINCT` 나 `GROUP BY` 가
> 있는 `Page` 에서 `AS` 없는 계산 열.

> **`return:` 을 생략한 파생 쿼리**는 이름대로 답합니다: `find`·`read`·`get`·`query`·`search`·`stream`...`By` 는 `List<Entity>` (`pageable: true` 면 `Page<Entity>`), `countBy` 는 `long`, `existsBy` 는 `boolean`, `deleteBy`·`removeBy` 와 그 밖의 이름은 `void` (3.0.261119 까지는 모두 `void` 였습니다). `@encrypt` 필드로 찾는 메서드는 아무것도 찾지 못하며, DSL 경고가 나옵니다(어노테이션 가이드 "@encrypt").

> **주의**: `methods` 목록이 없는 항목(예: `ProductRepository:` 아래에 메서드를 키로 적는 형식)은
> 읽히지 않습니다. 생성기가 경고를 출력하고 그 항목을 건너뜁니다.

### Repository 예시
```yaml
repository:
  Stock:
    methods:
      # 파생 쿼리 - query 없이 이름만으로
      - id: findByItemItemCodeAndWarehouse
        params:
          itemCode: string
          warehouse: string
        return: Optional<Stock>

      # JPQL
      - id: findLowStock
        params:
          threshold: int
        return: List<Stock>
        query: "SELECT s FROM Stock s WHERE s.onHand < :threshold ORDER BY s.onHand"

      # 페이징
      - id: findByWarehouse
        params:
          warehouse: string
        return: Page<Stock>
        pageable: true
```

### DDD / 헥사고날 번들에서 (포트로 노출)

`ddd-repository-port` 가 있는 번들에서는 선언한 메서드가 포트에도 나타나고,
어댑터가 Spring Data 메서드로 위임합니다.

| 선언 | 놓이는 곳 | 이유 |
|---|---|---|
| 조회 + 반환 `Root` / `Optional<Root>` / `List<Root>` + 페이징 아님 | `RootRepositoryPort` (도메인) | 도메인 서비스가 애그리거트를 찾는 질문 |
| 그 외 (`Page`, DTO 투영, count, 수정 쿼리) | `RootQueryPort` (애플리케이션) | 화면·조회용이거나 애그리거트를 거치지 않는 일괄 쓰기 |

```java
// StockRepositoryPort (생성)
Optional<Stock> findByItemItemCodeAndWarehouse(String itemCode, String warehouse);

// ShippingService (당신의 파일)
Stock stock = stockRepositoryPort.findByItemItemCodeAndWarehouse(code, "MAIN").orElseThrow(...);
```

---

## 7. Port 정의 개요

Transaction Port는 외부 시스템 연동을 위한 인터페이스 정의입니다.

### 기본 구조
```yaml
port:
  ServiceName:
    meta: dbms                  # 또는 http @url("https://..."), proto
    methods:
      methodName:
        params:
          param1: type
        return: ReturnType
        query: |                # dbms. http 포트의 메서드는 meta: method @get("/path")
          SELECT ...
```

### 포트 타입
| 타입 | 설명 |
|------|------|
| `dbms` | 데이터베이스 직접 연동 (Native SQL) |
| `http` | HTTP REST API 연동 |
| `proto` | gRPC 서비스 연동 |

상세 문법 및 예시: `elasticore-dsl-port-guide.md` 참조

---

## 8. Domain Service 와 프로세스 매니저 - 3.1 에서 제거됨

`domainService:` 와 `processManager:` 섹션은 3.1 부터 읽지 않습니다(issue 370). 이 섹션이 남은 프로젝트도
빌드됩니다: 빌드가 항목마다 알림을 출력하고(`DSL_WARN` 이 아닌 알림이라 `elcoreValidate -Pstrict` 는 세지
않습니다), 3.0 이 생성한 클래스는 당신의 코드가 쓰는 동안 남습니다. 둘 다 평범한 Spring 코드 몇 줄이니
직접 쓰고 그 항목을 지우세요.

도메인 서비스 - 어느 애그리거트 하나에도 속하지 않는 연산 - 는 `domain.service` 패키지
(`namespace.domainService`, 아키텍처 테스트가 도메인 코드로 검사하는 패키지)의 `@Service` 로, 걸치는
애그리거트의 리포지터리 포트를 생성자에서 받습니다:

```java
// domain/service/PricingService.java - 당신의 파일
import com.acme.shop.domain.repository.OrderRepositoryPort;
import com.acme.shop.domain.repository.ProductRepositoryPort;
import org.springframework.stereotype.Service;

@Service
public class PricingService {

    private final OrderRepositoryPort orders;
    private final ProductRepositoryPort products;

    public PricingService(OrderRepositoryPort orders, ProductRepositoryPort products) {
        this.orders = orders;
        this.products = products;
    }

    // 연산은 여기에.
}
```

프로세스 매니저 - 이벤트에 반응해 다음 단계를 진행하는 것 - 는 아래 두 어노테이션을 단 `@Component` 의
메서드입니다: 이벤트를 낸 트랜잭션이 커밋된 뒤, 자기 트랜잭션에서 돕니다. 다음 단계가 호출한 쪽의 트랜잭션
안에서(함께 롤백되게) 돌아야 하면, 두 어노테이션 대신 `@EventListener` 하나를 메서드에 붙입니다. 다른 컨텍스트의
이벤트는 그 컨텍스트의 다른 클래스처럼 import 합니다. `config.context` 는 DSL 이 경계를 넘겨 쓰는 타입을
검사하고, 코드가 import 하는 클래스는 검사하지 않습니다.

```java
// application/BillingListener.java - 당신의 파일
import com.acme.erp.domain.event.SalesOrderShippedEvent;
import com.acme.erp.domain.repository.InvoiceRepositoryPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class BillingListener {

    private final InvoiceRepositoryPort invoices;

    public BillingListener(InvoiceRepositoryPort invoices) {
        this.invoices = invoices;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(SalesOrderShippedEvent event) {
        // 다음 단계는 여기에.
    }
}
```

예: `elasticore-template-ddd` - `PricingService`, `LoyaltyListener`, 그리고 `billing` 의 `ReceiptingListener`
(`CrossContextEventTest` 가 shop 이 커밋한 주문을 billing 이 받는지, shop 이 롤백하면 받지 않는지 검사합니다).

## 9. 고급 기능

### 복합 키
> **동작:** JPA · **안 됨:** MyBatis (mode: mybatis) (빌드 중단)
여러 `@id` 필드 정의 시 자동으로 KeyDTO 클래스가 생성됩니다.
```yaml
entity:
  OrderItem:
    meta: entity
    fields:
      orderId: string @id
      itemSeq: int @id
      quantity: int
```

### 임베디드 엔티티
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 에서 다른 값 객체, 관계 또는 컬렉션을 담은 값 객체 (빌드 중단)
```yaml
entity:
  Address:
    meta: entity @embeddable
    fields:
      postNo: string(5) @Column(name="post_no", length=5)
      baseAddr: string(200) @Column(name="base_addr", length=200)

  User:
    meta: entity
    fields:
      userId: long @id @sequence
      address: Address -- Embedded address
```

### 상속
> **동작:** JPA; MyBatis (mode: mybatis) 는 `@abstract` 부모만 · **안 됨:** MyBatis (mode: mybatis) 에서 `@abstract` 가 아닌 부모, `@rollup`, `@discriminator` (빌드 중단)
```yaml
entity:
  Vehicle:
    meta: entity @abstract
    fields:
      id: string @id
      brand: string(50)

  Car:
    meta: entity @extend(Vehicle)
    fields:
      doors: int
      fuelType: FuelType
```

### 다중 템플릿 상속
```yaml
dto:
  MergedDTO:
    meta: dto @template(EntityA, EntityB)
    fields:
      extraField: string
```

---

## 10. 주의사항 및 해결방법 (Known Limitations & Workarounds)

### 10.1 잘못된 DSL 타입 (Invalid DSL Types)

필드 타입은 "3. 필드 타입" 의 표에 있는 것만 씁니다. 표에 없는 단어는 엔티티에 그대로 쓰여(`private uuid id;`) 컴파일되지 않습니다.
생성할 때 그런 단어를 경고하고, `uuid`, `short`, `byte`, `char`, `OffsetDateTime`, `ZonedDateTime` 이면 무엇을 쓸지도 알려 줍니다: `unresolved type 'uuid' - ... - write string(36), or string @id @genid for a generated key instead`.

| 잘못된 타입 | 대신 |
|-----------|------|
| `uuid` | `string(36)` - 키면 `string @id @genid` (UUID 생성) |
| `short`, `byte` | `int` |
| `char` | `string(1)` |
| `OffsetDateTime`, `ZonedDateTime` | `timestamp` |

`json`, `clob`, `blob`, `timestamp`, 크기 없는 `decimal` 은 3.0.260925 부터 표대로 생성됩니다 (그 전에는 컴파일되지 않았음).

```yaml
entity:
  Product:
    fields:
      productId: string @id @genid       # UUID 키 (UUID.randomUUID())
      metadata:  json                    # String + JSON 컬럼
      document:  clob                    # String, 행 안의 긴 문자열
      createdAt: timestamp               # Instant (한 순간)
```

### 10.2 소수가 있는 @min/@max
> **동작:** v3, Kotlin · **안 됨:** 2.x 호환 출력(output = 'v2')과 2.x 생성기 (`double`·`float` 의 소수 경계는 컴파일되지 않음)

`@Min`, `@Max` 는 `long` 만 받습니다. 그래서 3.0 코드는 `double`·`float` 에 소수가 있는 경계를 `@DecimalMin` /
`@DecimalMax` 로 씁니다. Hibernate Validator 는 이것을 어떤 숫자 타입에서도 검사합니다. 정수 경계는 `@Min` / `@Max`
그대로이고, `bigdecimal`·`money` 는 항상 `@DecimalMin` / `@DecimalMax` 입니다.

```yaml
fields:
  rating: double @min(0.5) @max(5.0)   # @DecimalMin("0.5") @DecimalMax("5.0")
  temperature: float @min(-273)        # @Min(-273)
  price: bigdecimal(10.2) @min(0.01)   # @DecimalMin("0.01")
```

2.x 호환 출력(`output = 'v2'`)은 2.x 가 늘 그랬듯 `@Min(0.5)` 를 쓰고, 이것은 컴파일되지 않습니다. 그 출력에서는 정수
경계를 쓰거나 3.0 코드로 생성하세요.

### 10.3 SQL 예약어, 그리고 복합 키 안의 관계
> **동작:** v3, Kotlin (JPA) · **안 됨:** 2.x 호환 출력(output = 'v2')과 2.x 생성기 (알리지 않음); MyBatis (mode: mybatis) 는 예약어를 따로 알림

Oracle, PostgreSQL, SQL Server 가 예약한 단어로 이름 붙은 테이블·컬럼은 그 DB 에서 만들 수 없습니다. Hibernate 는
기본으로 이름을 따옴표로 감싸지 않기 때문입니다: `order`, `group`, `user`, `date`, `level`, `comment`, `size`,
`number` 등. 엔티티 `Order` 는 테이블 `order` 가 됩니다. 3.0 코드는 생성할 때 엔티티마다 한 번, 이름마다 거절하는 DB 를 - `ddl.databases` 에 적은 DB 중에서 (`level`·`comment` 는 Oracle 만) - 짚어 알리고 계속
진행합니다:

```
[Shop] Order: the table order (Oracle, PostgreSQL, SQL Server and H2), the column group (Oracle, PostgreSQL, SQL Server and H2) are reserved words there and cannot be created unquoted - name it otherwise with @table / @column.
```

DSL 에서 다른 이름을 주세요. Java 이름은 그대로입니다:

```yaml
entity:
  Order:
    meta: entity @table(purchase_order)
    fields:
      orderId: long @id @sequence
      group: string(10) @column(group_code)
```

`@expose` 엔티티에서는 관계가 복합 키의 일부가 될 수 없습니다 (`itemSeq: int @id` 옆의 `order: Order @id @ManyToOne`).
컨트롤러가 키 필드마다 경로 변수로 받는데, 관계는 관련 엔티티 자체라 경로로 받을 수 없어 컨트롤러가 컴파일되지
않았습니다. 3.0 코드는 여기서 빌드를 멈춥니다:

```
[elcore3] Shop.OrderItem: its composite key holds the relation order: Order, and an exposed entity's controller takes each key field in the path, which a relation cannot be - key it by the related key's value (orderId: long @id), or do not expose it
```

키를 값으로 두거나(`orderId: long @id` 와 `itemSeq: int @id`, DSL 가이드의 "복합 키"), 엔티티를 노출하지 마세요.
`@service` 도 같습니다. 관계 하나가 키 전체일 때(`person: Person @id @OneToOne`)는 `@repository` 도 안 됩니다. `personId: long @id` 와 `person: Person @OneToOne @joinBy(personId)` 로 쓰세요. 이 어노테이션들이 없으면 관계가 든 키도 생성됩니다. `OrderItemIdentity` 에는 관계 대신 그 행의 키가 들어갑니다 (`Long order`). ddd 와 hexagonal 에서는 키에 든 다른 애그리거트 참조를 id 로 저장하고, id 는 관계가 있던 자리에 들어갑니다. `order: Order @id` 와 `itemSeq: int @id` 면 경로는 `/{orderId}/{itemSeq}` 이고, 이때는 위 어노테이션을 써도 됩니다.
키 필드가 여럿인 행은 그 필드를 모두 보내 가리킵니다 (3.1.0 부터). `item: OrderItem @ManyToOne` 이면 `itemOrderId` 와 `itemItemSeq` 입니다. 그런 행이 없으면 404, 일부만 보내면 빠진 필드를 알리는 400 이고, 보내지 않은 수정은 참조를 그대로 둡니다. 레이어드에서 키에 관계가 들어 있거나 키가 관계 하나인 행은 가리킬 수 없습니다. 이때 DTO 의 필드는 읽기 전용이고, DSL 경고가 대신 쓸 필드를 보여 줍니다.

생성되는 코드의 언어가 쓰는 단어는 필드, enum 상수, 명령, 메서드, 매개변수, 클래스의 이름이 될 수 없습니다. Java 는 `long`, `default`, `return` 등, Kotlin 은 `object`, `in`, `when` 등입니다. 3.1.0 부터 여기서 빌드를 멈춥니다
(그전에는 생성된 코드가 컴파일되지 않았습니다): `[shop] Notice.default: default is a word of Java, and no field of a class can be called that - give it another name; @column(default) keeps the name of its column`.
다른 이름은 모두 쓸 수 있고, 그 이름으로 생성되는 코드가 없는 경우(서비스가 없는 엔티티의 상태 이동, 클래스가 없는 namespace)도 쓸 수 있습니다. Kotlin enum 에는 `name` 과 `ordinal` 이 이미 있어서(Spring Boot 4 는 `entries` 도) 이 이름의 상수에서도 빌드를 멈춥니다. 클래스 안에 이미 있는 이름(`Companion`, `EntityConverter`, `CustomSerializer`)의 상수나 필드, 같은 enum 의 필드와 이름이 같은 상수에서도 멈춥니다. 클래스가 쓰는 타입과 이름이 같은 상수(`String`, `List`, `Map`)는 Kotlin 2 에서는 컴파일되고 1.9 에서는 안 되며, `entries` 는 그 반대입니다. Spring Boot 3 에서는 둘 다 DSL 경고를 냅니다. Java 에서는 같은 enum 의 필드와 이름이 같은 상수, enum 에 이미 있는 이름인 `declaringClass` 필드에서 빌드를 멈춥니다. 생성된 메서드가 이미 쓰는 이름이면 (키 이름이 `e`, `row`, `found` 등일 때) 매개변수 이름만 `e_` 가 됩니다. 경로, JSON, 컬럼은 `e` 그대로입니다.

### 10.4 @audited와 연관관계 (Relationships with Audited Entities)

엔티티가 `@audited` (Hibernate Envers)인 경우, 감사되지 않는 엔티티에 대한 모든 관계 필드는 `@org.hibernate.envers.NotAudited` 어노테이션이 필요합니다.

#### 예시
```yaml
# Entity with @audited
entity:
  Order:
    meta: entity @audited
    fields:
      orderId: long @id @sequence
      customer: Customer @ManyToOne      # Customer is NOT @audited
      orderItems: List<OrderItem> @OneToMany(mappedBy="order")  # OrderItem is NOT @audited

# Code generator automatically adds @NotAudited for relationships to non-audited entities
# Generated Java code:
# @NotAudited
# @ManyToOne
# private Customer customer;
#
# @NotAudited
# @OneToMany(mappedBy = "order")
# private List<OrderItem> orderItems;
```

#### 주의사항
- 코드 생성기가 대부분의 경우 자동으로 `@NotAudited` 추가
- 생성 후 검증 필요: 감사되지 않는 엔티티와의 관계에 `@NotAudited` 확인
- 누락된 경우 수동으로 추가하거나 YAML에 `@notaudited` 명시

```yaml
# Explicitly mark in YAML if needed
fields:
  customer: Customer @ManyToOne @notaudited
```

### 10.5 권장사항 요약

1. **타입 선택**: "3. 필드 타입" 표에 있는 타입만. `uuid` 대신 `string(36)`, UUID 키는 `string @id @genid`
2. **검증 범위**: `double`·`float` 의 `@min/@max` 에 쓴 소수는 3.0 코드에서 `@DecimalMin/@DecimalMax` 가 됩니다. 2.x 호환 출력에서는 정수를 쓰세요
3. **필드명**: SQL 예약어로 된 테이블·컬럼 이름은 3.0 코드가 생성할 때 알림 - `@table` / `@column` 으로 다른 이름을 줌 (10.3)
4. **감사 설정**: `@audited` 엔티티의 관계 필드는 생성 후 `@NotAudited` 검증
5. **코드 리뷰**: 생성된 Java 코드 컴파일 후 오류 확인 필수
