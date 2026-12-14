/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 *
 *   SPDX-License-Identifier: Apache-2.0
 */

package org.apache.jena.query.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecution;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.QuerySolution;
import org.apache.jena.query.ReadWrite;
import org.apache.jena.query.ResultSet;
import org.apache.jena.query.text.ShaclIndexMapping.FieldDef;
import org.apache.jena.query.text.ShaclIndexMapping.FieldOccurrence;
import org.apache.jena.query.text.ShaclIndexMapping.FieldType;
import org.apache.jena.query.text.ShaclIndexMapping.IndexProfile;
import org.apache.jena.query.text.assembler.ShaclIndexAssembler;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.ResourceFactory;
import org.apache.jena.sparql.path.Path;
import org.apache.jena.sparql.path.PathFactory;
import org.apache.jena.vocabulary.RDF;
import org.apache.lucene.store.ByteBuffersDirectory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * A query string over several default-search fields: {@code luc:query} returns the
 * entities that {@code ?totalHits} counts. Each term of the query string may match in any
 * of the fields, as Lucene's {@code MultiFieldQueryParser} reads it.
 */
public class TestSearchCountAgreement {

    private static final String NS = "http://example.org/";
    private static final String FIELD_IRI_PREFIX = "urn:jena:lucene:field#";
    private static final Node TITLE = NodeFactory.createURI(NS + "title");
    private static final Node ABSTRACT = NodeFactory.createURI(NS + "abstract");
    private static final String QUERY = "+flock* +migrat* -\\\"Yellow Sea\\\"";

    private Dataset dataset;

    @BeforeEach
    public void setUp() {
        TextQuery.init();

        FieldDef titleField = new FieldDef("title", FieldType.TEXT, null,
            true, true, false, false, false, true);
        FieldDef abstractField = new FieldDef("abstract", FieldType.TEXT, null,
            true, true, false, false, false, true);

        List<FieldOccurrence> rootOccurrences = Arrays.asList(
            occurrence(titleField, PathFactory.pathLink(TITLE), Collections.singleton(TITLE)),
            occurrence(abstractField, PathFactory.pathLink(ABSTRACT), Collections.singleton(ABSTRACT)));

        IndexProfile profile = new IndexProfile(
            NodeFactory.createURI(NS + "PaperShape"),
            Collections.singleton(NodeFactory.createURI(NS + "Paper")),
            "uri", "docType",
            Arrays.asList(titleField, abstractField),
            rootOccurrences,
            Collections.emptyList(),
            Collections.emptyList());

        ShaclIndexMapping mapping = new ShaclIndexMapping(Collections.singletonList(profile));
        TextIndexConfig config = new TextIndexConfig(ShaclIndexAssembler.deriveEntityDefinition(mapping));
        config.setShaclMapping(mapping);
        config.setValueStored(true);

        ShaclTextIndexLucene textIndex = new ShaclTextIndexLucene(new ByteBuffersDirectory(), config);
        Dataset baseDs = DatasetFactory.create();
        ShaclTextDocProducer producer = new ShaclTextDocProducer(baseDs.asDatasetGraph(), textIndex, mapping);
        dataset = TextDatasetFactory.create(baseDs, textIndex, true, producer);

        dataset.begin(ReadWrite.WRITE);
        try {
            Model model = dataset.getDefaultModel();
            // Both terms in one field.
            addPaper(model, "p1", "Flocking and migration", "Seasonal movement");
            // One term in each field.
            addPaper(model, "p2", "Migratory waders", "They gather in large flocks");
            // Both terms in the abstract; the excluded phrase in the title.
            addPaper(model, "p3", "Yellow Sea", "Flocks of migratory birds");
            // One term only.
            addPaper(model, "p4", "Flocks", "Resident birds");
            dataset.commit();
        } finally {
            dataset.end();
        }
    }

    @AfterEach
    public void tearDown() {
        if (dataset != null) {
            dataset.close();
        }
    }

    @Test
    public void hitsAreTheEntitiesThatTotalHitsCounts() {
        String sparql = "PREFIX luc: <urn:jena:lucene:index#>\n"
            + "SELECT ?s ?totalHits WHERE {\n"
            + "  (?hit ?s ?score ?totalHits) luc:query (\"default\" \"default\" \"" + QUERY + "\" \"\" \"\" 10 0) .\n"
            + "}";
        Set<String> entities = new TreeSet<>();
        long totalHits = -1;
        dataset.begin(ReadWrite.READ);
        try (QueryExecution qe = QueryExecutionFactory.create(sparql, dataset)) {
            ResultSet rs = qe.execSelect();
            while (rs.hasNext()) {
                QuerySolution row = rs.next();
                entities.add(row.getResource("s").getURI());
                totalHits = row.getLiteral("totalHits").getLong();
            }
        } finally {
            dataset.end();
        }
        assertEquals(new TreeSet<>(List.of(NS + "p1", NS + "p2")), entities);
        assertEquals(entities.size(), totalHits);
    }

    @Test
    public void matchNamesEachFieldATermMatchedIn() {
        String sparql = "PREFIX luc: <urn:jena:lucene:index#>\n"
            + "SELECT ?s ?field WHERE {\n"
            + "  (?hit ?s ?score) luc:query (\"default\" \"default\" \"" + QUERY + "\" \"\" \"\" 10 0) .\n"
            + "  (?hit ?field ?value) luc:match () .\n"
            + "}";
        Map<String, Set<String>> fieldsByEntity = new TreeMap<>();
        dataset.begin(ReadWrite.READ);
        try (QueryExecution qe = QueryExecutionFactory.create(sparql, dataset)) {
            ResultSet rs = qe.execSelect();
            while (rs.hasNext()) {
                QuerySolution row = rs.next();
                fieldsByEntity.computeIfAbsent(row.getResource("s").getURI(), k -> new TreeSet<>())
                    .add(row.getResource("field").getURI());
            }
        } finally {
            dataset.end();
        }
        assertEquals(Set.of(FIELD_IRI_PREFIX + "title"), fieldsByEntity.get(NS + "p1"));
        assertEquals(Set.of(FIELD_IRI_PREFIX + "title", FIELD_IRI_PREFIX + "abstract"),
            fieldsByEntity.get(NS + "p2"));
    }

    private void addPaper(Model model, String id, String title, String abstractText) {
        Resource paper = ResourceFactory.createResource(NS + id);
        model.add(paper, RDF.type, ResourceFactory.createResource(NS + "Paper"));
        model.add(paper, ResourceFactory.createProperty(TITLE.getURI()), title);
        model.add(paper, ResourceFactory.createProperty(ABSTRACT.getURI()), abstractText);
    }

    private static FieldOccurrence occurrence(FieldDef field, Path path, Set<Node> predicates) {
        return new FieldOccurrence(field, path, ShaclIndexAssembler.extractPathVariants(path),
            predicates, null, null, null, null);
    }
}
