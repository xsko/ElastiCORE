package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.model.pub.rules.verify.WordProbes.Place;
import io.elasticore.base.model.pub.rules.verify.WordProbes.Probe;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The places a word of the DSL is written at, each as a model, and the lines of dsl-words.txt that are tried there. In a
 * model # is the number of the line, % the line, and %% many lines, each a field of one declaration. The entity Common
 * and the enumeration CommonKind are there in every model.
 */
final class WordForms {

    private WordForms() {}

    /** An entity and an enumeration every line may name: Common, CommonKind. */
    static final String COMMON = String.join(
            "\n",
            "entity:",
            "  Common:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idc: long @id @sequence",
            "      titlec: string(30)",
            "enumeration:",
            "  CommonKind:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(2)",
            "      name: string(20)",
            "    enum:",
            "      ONE: 01, One",
            "      TWO: 02, Two",
            "");

    // ---- a field ----------------------------------------------------------------------

    static final Place FIELD = new Place(
            "field",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "      %%");

    static final Place FIELD_ALONE = new Place(
            "field (alone)",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "      at#: Q#",
            "      text#: text",
            "      m#: %",
            "  Q#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)",
            "      priceq#: money(10.2)");

    static final Place KEY = new Place(
            "key",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      m#: %",
            "      name#: string(30)");

    static final Place INHERITED = new Place(
            "inherited field",
            "entity:",
            "  T#:",
            "    meta: entity @abstract",
            "    fields:",
            "      qty#: int",
            "      %%",
            "  P#:",
            "    meta: entity @root @expose(20) @extend(T#)",
            "    fields:",
            "      id#: long @id @sequence");

    static final Place VALUE = new Place(
            "field of a value object",
            "entity:",
            "  V#:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      qty#: int",
            "      %%",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      v#: V# @embedded");

    static final Place VALUE_INHERITED = new Place(
            "field a value object inherits",
            "entity:",
            "  T#:",
            "    meta: entity @embeddable",
            "    fields:",
            "      qty#: int",
            "      %%",
            "  V#:",
            "    meta: entity @embeddable @dto @extend(T#)",
            "    fields:",
            "      own#: int",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      v#: V# @embedded");

    static final Place MEMBER = new Place(
            "field of a member",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      lines#: List<L#> @OneToMany(mappedBy=\"head#\") @cascade(ALL)",
            "  L#:",
            "    meta: entity @dto",
            "    fields:",
            "      idl#: long @id @sequence",
            "      head#: P#",
            "      qty#: int",
            "      %%");

    static final Place DTO_FIELD = new Place(
            "field of a DTO",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "dto:",
            "  P#DTO:",
            "    meta: dto @template(P#)",
            "    fields:",
            "      %%");

    static final Place PLAIN_DTO_FIELD = new Place(
            "field of a DTO of no entity", //
            "dto:",
            "  F#DTO:",
            "    meta: dto",
            "    fields:",
            "      qty#: int",
            "      %%");

    static final Place SEARCH_FIELD = new Place(
            "field of a search DTO",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "dto:",
            "  P#SrchDTO:",
            "    meta: dto @searchable(entity=P#, pageSize=20)",
            "    fields:",
            "      %%");

    static final Place RESULT_FIELD = new Place(
            "field of a search result DTO",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "dto:",
            "  P#RowDTO:",
            "    meta: dto @searchResult(entity=P#)",
            "    fields:",
            "      id#: long",
            "      %%");

    static final Place TO_ONE = new Place(
            "to-one relation",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      m#: %",
            "  Q#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)");

    static final Place TO_MANY = new Place(
            "to-many relation",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      m#: %",
            "  L#:",
            "    meta: entity @dto",
            "    fields:",
            "      idl#: long @id @sequence",
            "      namel#: string(30)",
            "      head#: P#");

    static final Place ENUM_FIELD = new Place(
            "field of an enumeration",
            "enumeration:",
            "  K#:",
            "    meta: enum",
            "    fields:",
            "      m#: %",
            "      name#: string(20)",
            "    enum:",
            "      ONE: 1, One",
            "      TWO: 2, Two",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      kind#: K#");

    static final Place COMMAND_FIELD = new Place(
            "parameter of a command",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "    commands:",
            "      act#:",
            "        qty#: int",
            "        m#: %");

    // ---- a meta line --------------------------------------------------------------------

    static final Place META = new Place(
            "entity",
            "entity:",
            "  P#:",
            "    meta: %",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "  T#:",
            "    meta: entity @abstract",
            "    fields:",
            "      base#: string(30)");

    static final Place META_ABSTRACT = new Place(
            "abstract entity",
            "entity:",
            "  T#:",
            "    meta: %",
            "    fields:",
            "      name#: string(30)",
            "      qty#: int",
            "  P#:",
            "    meta: entity @root @expose(20) @extend(T#)",
            "    fields:",
            "      id#: long @id @sequence");

    static final Place META_VALUE = new Place(
            "value object",
            "entity:",
            "  V#:",
            "    meta: %",
            "    fields:",
            "      name#: string(30)",
            "      qty#: int",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      v#: V# @embedded");

    static final Place META_MEMBER = new Place(
            "member",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      lines#: List<L#> @OneToMany(mappedBy=\"head#\") @cascade(ALL)",
            "  L#:",
            "    meta: %",
            "    fields:",
            "      idl#: long @id @sequence",
            "      head#: P#",
            "      name#: string(30)",
            "      qty#: int");

    static final Place META_DTO = new Place(
            "DTO",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "dto:",
            "  P#DTO:",
            "    meta: %");

    static final Place META_SEARCH = new Place(
            "search DTO",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "dto:",
            "  P#SrchDTO:",
            "    meta: %",
            "    fields:",
            "      name#: string(30) @search(like)");

    static final Place META_RESULT = new Place(
            "search result DTO",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      qty#: int",
            "dto:",
            "  P#RowDTO:",
            "    meta: %",
            "    fields:",
            "      id#: long",
            "      name#: string(30)");

    static final Place META_ENUM = new Place(
            "enumeration",
            "enumeration:",
            "  K#:",
            "    meta: %",
            "    fields:",
            "      code: string(1)",
            "      name: string(20)",
            "    enum:",
            "      ONE: 1, One",
            "      TWO: 2, Two",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      kind#: K#");

    static final Place META_HTTP = new Place(
            "HTTP port",
            "port:",
            "  H#Api:",
            "    meta: %",
            "    methods:",
            "      call#:",
            "        meta: method @get(\"/a\")",
            "        params:",
            "          key: string",
            "        return: string");

    static final Place META_HTTP_METHOD = new Place(
            "method of an HTTP port",
            "port:",
            "  H#Api:",
            "    meta: http @url(\"http://a\")",
            "    methods:",
            "      call#:",
            "        meta: %",
            "        params:",
            "          key: string",
            "        return: string");

    static final Place META_DBMS = new Place(
            "DBMS port",
            "port:",
            "  D#Db:",
            "    meta: %",
            "    methods:",
            "      count#:",
            "        params:",
            "          key: string",
            "        return: int",
            "        nativeQuery: true",
            "        query: SELECT COUNT(*) FROM t WHERE k = :key");

    static final Place META_DBMS_METHOD = new Place(
            "method of a DBMS port",
            "port:",
            "  D#Db:",
            "    meta: dbms",
            "    methods:",
            "      count#:",
            "        meta: %",
            "        params:",
            "          key: string",
            "        return: int",
            "        nativeQuery: true",
            "        query: SELECT COUNT(*) FROM t WHERE k = :key");

    static final Place META_PROTO = new Place(
            "proto port",
            "port:",
            "  G#Service:",
            "    meta: %",
            "    methods:",
            "      ask#:",
            "        params:",
            "          input: A#In",
            "        return: A#Out",
            "dto:",
            "  A#In:",
            "    meta: dto",
            "    fields:",
            "      a: string",
            "  A#Out:",
            "    meta: dto",
            "    fields:",
            "      b: string");

    static final Place META_PROTO_METHOD = new Place(
            "method of a proto port",
            "port:",
            "  G#Service:",
            "    meta: proto @server @client",
            "    methods:",
            "      ask#:",
            "        meta: %",
            "        params:",
            "          input: A#In",
            "        return: A#Out",
            "dto:",
            "  A#In:",
            "    meta: dto",
            "    fields:",
            "      a: string",
            "  A#Out:",
            "    meta: dto",
            "    fields:",
            "      b: string");

    static final Place META_REPOSITORY = new Place(
            "repository",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "repository:",
            "  P#:",
            "    meta: %",
            "    methods:",
            "      - id: findByName#",
            "        params:",
            "          name#: string",
            "        return: List<P#>");

    static final Place PORT_PARAMETER = new Place(
            "parameter of an HTTP port",
            "port:",
            "  H#Api:",
            "    meta: http @url(\"http://a\")",
            "    methods:",
            "      call#:",
            "        meta: method @HttpEndpoint(url=\"/a\", method=\"POST\", contentType=\"multipart/form-data\")",
            "        params:",
            "          key#: %",
            "        return: string");

    static final Place PROTO_DTO = new Place(
            "DTO of a proto port",
            "port:",
            "  G#Service:",
            "    meta: proto @server @client",
            "    methods:",
            "      ask#:",
            "        params:",
            "          input: A#In",
            "        return: A#Out",
            "dto:",
            "  A#In:",
            "    meta: %",
            "    fields:",
            "      a: string",
            "  A#Out:",
            "    meta: dto",
            "    fields:",
            "      b: string");

    static final Place SIGN_IN = new Place(
            "field of a sign-in entity",
            "entity:",
            "  P#:",
            "    meta: entity @root @editable @expose(20) @signin @owner(id#) @access(read=owner, create=public, update=owner)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)! @login",
            "      word#: string(100)! @password",
            "      m#: %");

    static final Place STATES = new Place(
            "field beside a lifecycle",
            "enumeration:",
            "  K#:",
            "    meta: enum",
            "    fields:",
            "      name: string(20)",
            "    enum:",
            "      ONE: One",
            "      TWO: Two",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      kind#: K#",
            "      m#: %",
            "    states:",
            "      kind#:",
            "        initial: ONE",
            "        act: ONE -> TWO");

    static final Place AUDITED = new Place(
            "field of an audited entity",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20) @audited",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      m#: %",
            "  Q#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)");

    static final Place VIEWED = new Place(
            "field where the views are on",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20) @jsonview",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      m#: %",
            "  Q#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)",
            "  L#:",
            "    meta: entity @dto",
            "    fields:",
            "      idl#: long @id @sequence",
            "      head#: P#");

    static final Place META_VIEWED = new Place(
            "entity with a @view",
            "entity:",
            "  P#:",
            "    meta: %",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30) @view(r)",
            "      qty#: int");

    static final Place META_RESULT_VIEWED = new Place(
            "search result DTO with a @view",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "dto:",
            "  P#RowDTO:",
            "    meta: %",
            "    fields:",
            "      id#: long",
            "      name#: string(30) @view(c)");

    static final Place ROLLUP = new Place(
            "entity in its parent's table",
            "entity:",
            "  T#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      kind#: string(30) @formula(\"dtype\")",
            "  P#:",
            "    meta: %",
            "    fields:",
            "      name#: string(30)");

    static final Place REFERRED = new Place(
            "DTO field of a joined value",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      at#: Q#",
            "  Q#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)",
            "dto:",
            "  P#DTO:",
            "    meta: dto @template(P#)",
            "    fields:",
            "      m#: %");

    static final Place SEARCHED = new Place(
            "field of an entity with a service alone",
            "entity:",
            "  P#:",
            "    meta: entity @root @service(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      m#: %",
            "  Q#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)",
            "  L#:",
            "    meta: entity @dto",
            "    fields:",
            "      idl#: long @id @sequence",
            "      head#: P#");

    static final Place LIST = new Place(
            "to-many relation the DTO carries",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "      m#: List<L#> @OneToMany(mappedBy=\"head#\") @cascade(ALL) @dtype(List<L#DTO>) %",
            "  L#:",
            "    meta: entity @dto",
            "    fields:",
            "      idl#: long @id @sequence",
            "      namel#: string(30)",
            "      head#: P#");

    static final Place SEARCH_LIST = new Place(
            "field of a search DTO, over a to-many relation",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      m#: List<L#> @OneToMany(mappedBy=\"head#\")",
            "  L#:",
            "    meta: entity @dto",
            "    fields:",
            "      idl#: long @id @sequence",
            "      head#: P#",
            "dto:",
            "  P#SrchDTO:",
            "    meta: dto @searchable(entity=P#, pageSize=20)",
            "    fields:",
            "      m#: %");

    static final Place SEARCH_ONE = new Place(
            "field of a search DTO, over a to-one relation",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      m#: Q#",
            "  Q#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)",
            "dto:",
            "  P#SrchDTO:",
            "    meta: dto @searchable(entity=P#, pageSize=20)",
            "    fields:",
            "      m#: %");

    static final Place VALUE_FIELD = new Place(
            "field that holds a value object",
            "entity:",
            "  V#:",
            "    meta: entity @embeddable @dto",
            "    fields:",
            "      city#: string(30)",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      m#: %");

    static final Place DECLARED = new Place(
            "key of an entity",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "    %");

    static final Place DECLARED_DTO = new Place(
            "key of a DTO", //
            "dto:",
            "  F#DTO:",
            "    meta: dto",
            "    fields:",
            "      name#: string(30)",
            "    %");

    static final Place DECLARED_ENUM = new Place(
            "key of an enumeration",
            "enumeration:",
            "  K#:",
            "    meta: enum",
            "    fields:",
            "      name: string(20)",
            "    enum:",
            "      ONE: One",
            "    %");

    static final Place DECLARED_PORT = new Place(
            "key of a port",
            "port:",
            "  H#Api:",
            "    meta: http @url(\"http://a\")",
            "    methods:",
            "      call#:",
            "        meta: method @get(\"/a\")",
            "        return: string",
            "    %");

    static final Place DECLARED_REPOSITORY = new Place(
            "key of a repository",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "repository:",
            "  P#:",
            "    methods:",
            "      - id: findByName#",
            "        params:",
            "          name#: string",
            "        return: List<P#>",
            "    %");

    static final Place METHOD_OF_REPOSITORY = new Place(
            "method of a repository",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "repository:",
            "  P#:",
            "    methods:",
            "      - id: findByName#",
            "        params:",
            "          name#: string",
            "        return: List<P#>",
            "        %");

    static final Place METHOD_OF_DBMS = new Place(
            "method of a DBMS port, by its keys",
            "port:",
            "  D#Db:",
            "    meta: dbms",
            "    methods:",
            "      count#:",
            "        params:",
            "          key: string",
            "        return: int",
            "        query: SELECT COUNT(*) FROM t WHERE k = :key",
            "        nativeQuery: true",
            "        %");

    static final Place SETTING = new Place(
            "setting of env.yml",
            "enumeration:",
            "  K#:",
            "    meta: enum @db(code) @json(code)",
            "    fields:",
            "      code: string(1)",
            "      name: string(20)",
            "    enum:",
            "      ONE: 1, One",
            "      TWO: 2, Two",
            "entity:",
            "  T#:",
            "    meta: entity @abstract",
            "    fields:",
            "      madeBy#: string(20)",
            "  P#:",
            "    meta: entity @root @expose(20) @extend(T#) @access(read=owner, *=admin) @owner(name#) @event(Paid) -- thing",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)! @view(r) -- the name",
            "      kind#: K#",
            "      at#: Q#",
            "      note#: string(30) @env:shout",
            "  Q#:",
            "    meta: entity @root @repository",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)");

    /** A row that carries the row of another entity, which the same readers may read. */
    static final Place SETTING_NESTED = new Place(
            "setting of env.yml, beside a nested row",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20) @access(read=user, *=admin)",
            "    fields:",
            "      id#: long @id @sequence",
            "      to#: Q# @dtype(Q#DTO)",
            "  Q#:",
            "    meta: entity @root @expose(20) @access(read=user, *=admin)",
            "    fields:",
            "      idq#: long @id @sequence",
            "      nameq#: string(30)");

    static final Place SETTING_PORT = new Place(
            "setting of env.yml, beside ports",
            "port:",
            "  H#Api:",
            "    meta: http @url(\"http://a\")",
            "    methods:",
            "      call#:",
            "        meta: method @get(\"/a\")",
            "        params:",
            "          key: string",
            "        return: string",
            "  G#Service:",
            "    meta: proto @server @client",
            "    methods:",
            "      ask#:",
            "        params:",
            "          input: A#In",
            "        return: A#In",
            "dto:",
            "  A#In:",
            "    meta: dto",
            "    fields:",
            "      a: string");

    /** A repository with a query of its own, for the setting about it; JPQL is refused over MyBatis. */
    static final Place SETTING_QUERY = new Place(
            "setting of env.yml, beside a query",
            "entity:",
            "  P#:",
            "    meta: entity @root @expose(20)",
            "    fields:",
            "      id#: long @id @sequence",
            "      name#: string(30)",
            "repository:",
            "  P#:",
            "    methods:",
            "      - id: allOf#",
            "        query: SELECT p FROM P# p WHERE p.name# = :name",
            "        params:",
            "          name: string",
            "        return: List<P#>");

    /** The places of a setting, which is a domain's: each line has a domain of its own. */
    static final List<Place> SETTINGS = Arrays.asList(SETTING, SETTING_NESTED, SETTING_PORT, SETTING_QUERY);

    /** The names of several places at once, in the table of the lines. */
    private static final Map<String, List<Place>> GROUPS = new HashMap<String, List<Place>>();

    static {
        GROUPS.put("FIELDS", Arrays.asList(FIELD, INHERITED, VALUE, VALUE_INHERITED, MEMBER));
        GROUPS.put("DTOS", Arrays.asList(DTO_FIELD, PLAIN_DTO_FIELD, RESULT_FIELD));
    }

    /** One @a|b|c(...) in a line stands for a line with each of the names. */
    private static final Pattern NAMES = Pattern.compile("@(\\w+(?:\\|\\w+)+)");

    /** The lines of dsl-words.txt, each at each of its places. */
    static List<Probe> read() throws IOException {
        List<Probe> out = new ArrayList<Probe>();
        int number = 0;
        for (String line : text().split("\n")) {
            number++;
            if (line.trim().isEmpty() || line.startsWith("#")) continue;
            String[] parts = line.split(" \\| ", 3);
            String silent = parts.length < 3 ? null : parts[2].trim();
            for (String name : parts[0].trim().split(" +")) {
                for (Place place : places(name)) {
                    for (String form : named(parts[1].trim())) out.add(new Probe(place, form, silent, number));
                }
            }
        }
        return out;
    }

    /** A line of each place of the table, by its letter, with room for more words. */
    private static final String[][] ROOM = {
        {"E", "META", "entity @root @expose(20) {%}"},
        {"F", "FIELD", "string(30) {%}"},
        {"F", "SEARCHED", "string(30) {%}"},
        {"O", "TO_ONE", "Q# {%}"},
        {"O", "SEARCHED", "Q# {%}"},
        {"L", "TO_MANY", "List<L#> @OneToMany(mappedBy=\"head#\") {%}"},
        {"L", "SEARCHED", "List<L#> @OneToMany(mappedBy=\"head#\") {%}"},
        {"D", "META_DTO", "dto @template(P#) {%}"},
        {"T", "DTO_FIELD", "string(30) {%}"},
        {"S", "META_SEARCH", "dto @searchable(entity=P#, pageSize=20) {%}"},
        {"Q", "SEARCH_FIELD", "string(30) {%}"},
        {"N", "META_ENUM", "enum {%}"},
        {"C", "ENUM_FIELD", "string(20) {%}"},
        {"P", "META_HTTP", "http @url(\"http://a\") {%}"},
        {"M", "META_HTTP_METHOD", "method @get(\"/a\") {%}"},
        {"A", "PORT_PARAMETER", "string {%}"},
        {"R", "META_REPOSITORY", "repository {%}"},
        {"X", "COMMAND_FIELD", "string(30) {%}"}
    };

    /** Not tried there: a @template on an entity stops the build, and an @aggregate takes a search DTO away. */
    private static final List<String> NOT_TRIED = Arrays.asList("E template", "S aggregate");

    private static final Pattern WHOLE = Pattern.compile("\\{(@([\\w|]+)(\\((?:[^()]|\\([^()]*\\))*\\))?)}");

    /**
     * The words at the places they are not read at, many to a line: none of them may change anything there, or the
     * sentence that sends the developer to another place is untrue.
     *
     * @param places the letters of the places each word is read at
     */
    static List<Probe> elsewhere(Map<String, String> places) throws IOException {
        // Every form a word has: @search(like) does nothing on a relation, and @search(eq) does.
        Map<String, List<String>> forms = new TreeMap<String, List<String>>();
        for (Probe p : read()) {
            Matcher m = WHOLE.matcher(p.form);
            if (!m.find()) continue;
            List<String> known =
                    forms.computeIfAbsent(m.group(2).toLowerCase(java.util.Locale.ROOT), k -> new ArrayList<String>());
            if (!known.contains(m.group(1))) known.add(m.group(1));
        }
        List<Probe> out = new ArrayList<Probe>();
        for (String[] room : ROOM) {
            // Of a word written twice on a line the first is read: each form in a round of its own.
            for (int round = 0; ; round++) {
                List<String> words = new ArrayList<String>();
                for (Map.Entry<String, String> e : places.entrySet()) {
                    List<String> known = forms.get(e.getKey());
                    // A parameter of a command is a field of a DTO.
                    boolean read = e.getValue().contains("X".equals(room[0]) ? "T" : room[0]);
                    if (known != null
                            && round < known.size()
                            && !read
                            && !NOT_TRIED.contains(room[0] + " " + e.getKey())) words.add(known.get(round));
                }
                if (words.isEmpty()) break;
                for (int i = 0; i < words.size(); i += 20) {
                    String line = String.join(" ", words.subList(i, Math.min(i + 20, words.size())));
                    out.add(new Probe(places(room[1]).get(0), room[2].replace("%", line)));
                }
            }
        }
        return out;
    }

    private static List<String> named(String form) {
        Matcher m = NAMES.matcher(form);
        if (!m.find()) return Collections.singletonList(form);
        List<String> out = new ArrayList<String>();
        for (String name : m.group(1).split("\\|")) {
            out.add(form.substring(0, m.start(1)) + name + form.substring(m.end(1)));
        }
        return out;
    }

    private static List<Place> places(String name) {
        List<Place> group = GROUPS.get(name);
        if (group != null) return group;
        try {
            return Collections.singletonList(
                    (Place) WordForms.class.getDeclaredField(name).get(null));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("dsl-words.txt: no place " + name, e);
        }
    }

    private static String text() throws IOException {
        try (InputStream in = WordForms.class.getResourceAsStream("/dsl-words.txt")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n = in.read(buffer); n > 0; n = in.read(buffer)) out.write(buffer, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }
}
