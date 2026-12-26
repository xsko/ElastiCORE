### Bug Fixes (`mapping: xml` - a build of one domain)

#### `elcore3 -Pdomain` keeps the mapping of the other domains in one entity package
- Why: two domains with `mapping: xml` whose entities are in one package share one `META-INF/orm.xml`. `elcore3 -Pdomain=a` kept in it only the
  classes of packages that `a` does not use, so every entity of `b` was gone from the file until the next build of all domains. An application
  started in between did not know those entities. With a package for each domain nothing was lost.
- Now a class stays when a domain that is not built declares its entity, whatever package it is in, with the entity's key class and its generated half
  (`LineIdentity`, `OrderBase`). What the domain that is built no longer has still goes.
- The same file keeps two more parts it lost:
  - the entities of a module that is not in the build, when `-Pdomain` is given too;
  - those of a module that is not in the build with `merge = false`, in the `elasticore-orm.xml` beside an `orm.xml` of your own.
- When upgrading: nothing to do. An `orm.xml` that lost a part has it again after a build of every domain.
- Checked: `PartOfTheProjectTest` builds two domains, then one alone, and compares every file: JPA with the mapping in XML and with GraphQL, MyBatis and
  MongoDB, each layered, ddd and hexagonal, with one package and with two, with `merge` and without; and the same for a part of the modules.
- Files: `RulesGenRunner`, `OrmMapping`; `PartOfTheProjectTest`, `ModulesProject`.
