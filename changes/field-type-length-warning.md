### Bug Fixes (DSL warnings - a type's brackets and `!`)

#### A length, precision or `!` that the loader reads otherwise than it looks is a DSL warning that names the field
- Why (issue 480): `memo: string(!00)` - `100` typed with shift held on the `1` - gave no warning. The loader takes a
  `!` anywhere in the type as "required" and removes every `!`, then reads the brackets as the length: the field was
  NOT NULL with length 0, so the DTO got `@Size(max=0)` and the only value it took was the empty string. Other forms
  were taken as silently: `string(0)`, `string()`, `string(-5)`, `string(100` (no `)`: no length at all); with
  `string(1O0)` or `string( 100 )` the entity was not generated - `Rule 'jpa-column' failed: For input string: "1O0"`,
  a `NumberFormatException` from `Field.getLength()` that named neither the field nor the line; `decimal(10.x)` and
  `money(14.x)` became an unknown type that the unresolved-type check skips (its name holds a `.`). The type ends at a
  space, so `decimal(10, 2)` was the unknown type `decimal(10,` - said only as `unresolved type 'decimal(10,'` - and
  the `!` of `money(14, 2)!` was not read: the field was not required.
- Now: while the 3.0 rule engine loads the model (`elcore3`, `elcoreValidate`, `elcoreRulesCheck`), the type written
  first on an entity or DTO field line or a command parameter is a DSL warning, said once, when:
  - a `!` is anywhere but at the end of the type:
    `[shop] Product.memo: string(!00) - a ! inside the type is read as "required" and taken out; write it last, as in string(30)!`
    (`string!(100)` is told `as in string(100)!`);
  - the length is not a whole number above 0:
    `[shop] Product.memo: string(1O0) - a length is a whole number above 0, as in string(30)` (also `0`, `00`, empty,
    negative, a space or a `.` inside, more than an `int` holds);
  - its `(` is not closed: `[shop] Product.memo: string(100 is not closed - the length is not read`
    (`decimal(10.2 is not closed - it is not a type`);
  - a `decimal`, `bigdecimal` or `money` precision is not `p.s` or `p,s`, which TypeInfo reads as no type:
    `[shop] Product.price: decimal(10.x) is not a type - its precision and scale are p.s or p,s, as in decimal(10.2)`;
  - a space is inside the brackets, where the loader ends the type:
    `[shop] Product.price: decimal(10, 2) - a type is written without spaces, as in decimal(10,2)`, and with a `!`
    after the `)`: `money(14, 2)! - a type is written without spaces, as in money(14,2)!; the ! after the space is not read`.
    Under the rule engine the unresolved-type warning no longer says the same field again (`unresolved type
    'decimal(10,'`); it still names every other type it cannot find, and says everything as before for the 2.x
    generator;
  - an annotation is written against a `decimal`, `bigdecimal` or `money`, which keeps it in the type:
    `[shop] Product.price: decimal(10.2)!@min(0) is not a type - the type ends at a space, as in decimal(10.2)! @min(0)`.

  Being a DSL warning, `elcoreValidate -Pstrict` fails on it. Not said, because the guides, the samples or the tests
  write them and they are read as written: `string`, `string(30)`, `string(30)!`, `text(2000)`, `decimal`,
  `decimal(10.2)`, `decimal(15,2)`, `DECIMAL(25,5)`, `bigdecimal(12.2)!`, `money`, `money(14.2)!`, `Money(14,2)`,
  `biginteger`, `quantity!`, `Member!`, `Address! @Embedded`, `List<OrderItem>`, `common:Grade!`, `--`, a length
  written as `@length`'s own arguments (`string(min=2, max=30)`), a line that starts with an annotation, and an
  annotation or a tab against a length (`string(30)!@id`), which the loader reads as `@length(30)` and `@id`.
  `biginteger(n)` and a type starting with `!` are left to the unresolved-type warning that already names them.
  `Field.getLength()` reads a length that is no number as no length (-1), as `getMaxLength()` always did, so the
  entity is generated and the warning names the line.
- Unchanged: generated code - the check only stores a warning, and `getLength()` returns what it did for every
  length that is a number. The 2.x generator (annotation processor, `elcore`) does not say it: it fails the build on
  any DSL warning, and a project that built there yesterday must build today. For a length that is no number it now
  says nothing at all: its run printed `Failed to collect schema from domain: <domain> - For input string: "1O0"` and,
  in the one-domain project it was tried on, wrote no `schema.yml`; now `schema.yml` is written, with that field a
  `string` of no length. Its entity and DTO are
  what they were - `@Column(name = "code", length = 1O0)`, which does not compile, or `length =  100 `, which does,
  and no `@Size`.
- Checked: `AnnotationWordsTest` - each warning's text, the forms above not said, every entity, DTO and command line of
  the 13 sample blueprints read without a warning, the loader saying it under the rule engine only, once, with a rule
  set of the project's own; `UnclosedAnnotationWarningTest` - `elcore3` says the five once each, `money(14, 2)!` not
  again as an unresolved type while `biginteger(20)` still is, `string(30)!@unique` not at all, and the run ends with
  0 (before, `Product.java` failed on `string(1O0)` and the run ended with 1), and `elcoreValidate -Pstrict` fails on
  them and passes once the types are written as the guides write them; `ComplexLengthParameterTest` - `getLength()`
  of `string(1O0)` and `string( 100 )` is -1, of `string(100)` 100, `string(!00)` still reads as required with
  length 0, and `string(30)!@id` (a tab before `@id` too) as required, length 30 and the key. The tests of the
  warnings and of `getLength()` failed before the change. `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `AnnotationWords`, `AbstractModelLoader`, `Field`, `ModelExtractor`, `AnnotationWordsTest`,
  `UnclosedAnnotationWarningTest`, `ComplexLengthParameterTest`, DSL guide (en, ko).
