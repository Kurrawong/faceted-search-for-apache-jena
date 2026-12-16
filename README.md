# Faceted Search for Apache Jena

Faceted search for Apache Jena using Apache Lucene. It adds an entity-per-document index to `jena-text`. SHACL shapes declare which resources become one Lucene document and which property paths fill its fields. The SPARQL property functions `luc:query`, `luc:facet` and `luc:match` then search, filter, sort and count facets in one Lucene search.

This repository is not Apache Jena, and it is not an Apache Software Foundation project. It started as a copy of [apache/jena](https://github.com/apache/jena) and merges upstream changes. Report problems with this index in this repository's issues, not on the Apache Jena mailing lists or issue tracker.

- Documentation: [docs/](docs/), starting with the [user guide](docs/01-user-guide.md) and the [SPARQL API](docs/02-sparql-api.md).
- Docker images: `ghcr.io/kurrawong/faceted-search-for-apache-jena` and `ghcr.io/kurrawong/faceted-search-for-apache-jena-loader`.

Apache, Apache Jena, Jena, Apache Lucene, Lucene and Fuseki are trademarks of The Apache Software Foundation.

The upstream Apache Jena README follows.

---

Jena README
===========

Welcome to Apache Jena, a Java framework for writing Semantic Web applications.

See https://jena.apache.org/ for the project website, including documentation.

The codebase for the active modules is in git:

https://github.com/apache/jena
