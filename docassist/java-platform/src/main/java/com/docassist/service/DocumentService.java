package com.docassist.service;

import com.docassist.model.Document;
import jakarta.xml.transform.Source;
import jakarta.xml.transform.Transformer;
import jakarta.xml.transform.TransformerFactory;
import jakarta.xml.transform.stream.StreamResult;
import jakarta.xml.transform.stream.StreamSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Core service for document lifecycle management.
 *
 * Uses an in-memory store (ConcurrentHashMap) to keep the prototype
 * self-contained. In production this would be backed by a relational
 * or document database.
 *
 * Responsibilities:
 *  - CRUD operations on Document entities
 *  - XSLT transformation of XML content to HTML
 *  - Filtering / search by category and keyword
 */
@Slf4j
@Service
public class DocumentService {

    /** Thread-safe in-memory document store: documentId -> Document */
    private final Map<String, Document> store = new ConcurrentHashMap<>();

    private final TransformerFactory transformerFactory;

    public DocumentService() {
        // Saxon XSLT 3.0 processor
        this.transformerFactory = TransformerFactory.newInstance(
                "net.sf.saxon.TransformerFactoryImpl", null);
        seedSampleDocuments();
    }

    // -----------------------------------------------------------------------
    // CRUD
    // -----------------------------------------------------------------------

    public Document save(Document doc) {
        if (doc.getId() == null) {
            doc = Document.create(
                    doc.getTitle(), doc.getCategory(),
                    doc.getXmlContent(), doc.getSummary(), doc.getAuthor());
        }
        store.put(doc.getId(), doc);
        log.info("Saved document id={} title='{}'", doc.getId(), doc.getTitle());
        return doc;
    }

    public Optional<Document> findById(String id) {
        return Optional.ofNullable(store.get(id));
    }

    public List<Document> findAll() {
        return new ArrayList<>(store.values());
    }

    public List<Document> findByCategory(String category) {
        return store.values().stream()
                .filter(d -> category.equalsIgnoreCase(d.getCategory()))
                .collect(Collectors.toList());
    }

    public List<Document> search(String keyword) {
        String kw = keyword.toLowerCase();
        return store.values().stream()
                .filter(d -> d.getTitle().toLowerCase().contains(kw)
                        || (d.getSummary() != null && d.getSummary().toLowerCase().contains(kw)))
                .collect(Collectors.toList());
    }

    public boolean delete(String id) {
        boolean removed = store.remove(id) != null;
        if (removed) log.info("Deleted document id={}", id);
        return removed;
    }

    public void markRagIndexed(String id) {
        findById(id).ifPresent(doc -> {
            doc.setRagIndexed(true);
            store.put(id, doc);
        });
    }

    // -----------------------------------------------------------------------
    // XSLT Transformation
    // -----------------------------------------------------------------------

    /**
     * Transforms the document's XML content to an HTML fragment
     * using the bundled XSLT stylesheet.
     *
     * @param id document ID
     * @return rendered HTML string
     * @throws DocumentNotFoundException if no document exists with that ID
     * @throws XsltTransformException    if the transformation fails
     */
    public String transformToHtml(String id) {
        Document doc = findById(id)
                .orElseThrow(() -> new DocumentNotFoundException("Document not found: " + id));

        try {
            ClassPathResource xsltResource = new ClassPathResource("xslt/doc-transform.xslt");
            Source xsltSource = new StreamSource(xsltResource.getInputStream());
            Transformer transformer = transformerFactory.newTransformer(xsltSource);

            Source xmlSource = new StreamSource(new StringReader(doc.getXmlContent()));
            StringWriter result = new StringWriter();
            transformer.transform(xmlSource, new StreamResult(result));

            return result.toString();
        } catch (Exception e) {
            log.error("XSLT transformation failed for doc id={}", id, e);
            throw new XsltTransformException("Failed to render document: " + e.getMessage());
        }
    }

    // -----------------------------------------------------------------------
    // Seed data
    // -----------------------------------------------------------------------

    private void seedSampleDocuments() {
        Document d1 = Document.create(
                "Getting Started with DocAssist",
                "Guide",
                buildGettingStartedXml(),
                "Introduction to the DocAssist platform and its core features.",
                "DocAssist Team");
        store.put(d1.getId(), d1);

        Document d2 = Document.create(
                "RAG Pipeline Architecture",
                "Architecture",
                buildRagArchitectureXml(),
                "Design and implementation guide for the Retrieval-Augmented Generation pipeline.",
                "Engineering Team");
        store.put(d2.getId(), d2);

        Document d3 = Document.create(
                "XSLT Transformation Reference",
                "Reference",
                buildXsltReferenceXml(),
                "Reference documentation for the XSLT stylesheet used to render documentation pages.",
                "DocAssist Team");
        store.put(d3.getId(), d3);

        log.info("Seeded {} sample documents", store.size());
    }

    private String buildGettingStartedXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <document version="1.0">
                  <metadata>
                    <title>Getting Started with DocAssist</title>
                    <category>Guide</category>
                    <author>DocAssist Team</author>
                    <version>1.0</version>
                  </metadata>
                  <body>
                    <section id="overview">
                      <heading>Overview</heading>
                      <para>DocAssist is a Java-based online help and technical documentation
                      platform that combines structured XML authoring with AI-powered search
                      using Retrieval-Augmented Generation (RAG).</para>
                    </section>
                    <section id="features">
                      <heading>Key Features</heading>
                      <list>
                        <item>XML-based document authoring with XSLT rendering</item>
                        <item>AI-powered Q&amp;A via integrated RAG service</item>
                        <item>REST API for programmatic access</item>
                        <item>Category-based document organisation</item>
                        <item>Full-text keyword search</item>
                      </list>
                    </section>
                    <section id="quickstart">
                      <heading>Quick Start</heading>
                      <para>Start the Java platform on port 8080 and the Python RAG service
                      on port 8000. Open your browser at http://localhost:8080 to access
                      the documentation portal.</para>
                      <code language="bash">
                        docker compose up --build
                      </code>
                    </section>
                  </body>
                </document>
                """;
    }

    private String buildRagArchitectureXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <document version="1.0">
                  <metadata>
                    <title>RAG Pipeline Architecture</title>
                    <category>Architecture</category>
                    <author>Engineering Team</author>
                    <version>1.0</version>
                  </metadata>
                  <body>
                    <section id="intro">
                      <heading>Introduction</heading>
                      <para>The RAG (Retrieval-Augmented Generation) pipeline enriches LLM
                      responses with relevant passages retrieved from the documentation corpus,
                      reducing hallucinations and grounding answers in verified content.</para>
                    </section>
                    <section id="components">
                      <heading>Pipeline Components</heading>
                      <list>
                        <item>Ingestion: XML documents are chunked and vectorised</item>
                        <item>Index: TF-IDF vectors stored in an in-memory index</item>
                        <item>Retrieval: Cosine similarity search over chunk vectors</item>
                        <item>Augmentation: Retrieved context prepended to the LLM prompt</item>
                        <item>Generation: LLM produces a grounded answer</item>
                      </list>
                    </section>
                    <section id="integration">
                      <heading>Java–Python Integration</heading>
                      <para>The Java platform communicates with the Python RAG service via
                      HTTP REST. WebClient (Spring WebFlux) is used for non-blocking calls.
                      The integration layer handles authentication, error mapping, and
                      circuit-breaking to ensure platform resilience.</para>
                    </section>
                  </body>
                </document>
                """;
    }

    private String buildXsltReferenceXml() {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <document version="1.0">
                  <metadata>
                    <title>XSLT Transformation Reference</title>
                    <category>Reference</category>
                    <author>DocAssist Team</author>
                    <version>1.0</version>
                  </metadata>
                  <body>
                    <section id="overview">
                      <heading>Overview</heading>
                      <para>DocAssist uses XSLT 3.0 (via the Saxon-HE processor) to transform
                      XML source documents into styled HTML5 output. This decouples content
                      authoring from presentation.</para>
                    </section>
                    <section id="elements">
                      <heading>Supported XML Elements</heading>
                      <list>
                        <item>document — root element</item>
                        <item>metadata/title — rendered as &lt;h1&gt;</item>
                        <item>section — rendered as &lt;article&gt; with anchor</item>
                        <item>heading — rendered as &lt;h2&gt;</item>
                        <item>para — rendered as &lt;p&gt;</item>
                        <item>list/item — rendered as &lt;ul&gt;&lt;li&gt;</item>
                        <item>code — rendered as &lt;pre&gt;&lt;code&gt;</item>
                        <item>note — rendered as a styled callout box</item>
                      </list>
                    </section>
                  </body>
                </document>
                """;
    }

    // -----------------------------------------------------------------------
    // Inner exception types
    // -----------------------------------------------------------------------

    public static class DocumentNotFoundException extends RuntimeException {
        public DocumentNotFoundException(String message) { super(message); }
    }

    public static class XsltTransformException extends RuntimeException {
        public XsltTransformException(String message) { super(message); }
    }
}
