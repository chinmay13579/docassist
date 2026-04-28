package com.docassist.service;

import com.docassist.model.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;

/**
 * Unit tests for DocumentService.
 *
 * Uses AssertJ for fluent assertions and JUnit 5 @Nested classes to
 * group related scenarios. No Spring context is loaded — the service
 * is instantiated directly, keeping tests fast.
 */
class DocumentServiceTest {

    private DocumentService service;

    @BeforeEach
    void setUp() {
        service = new DocumentService();   // seeds 3 sample documents
    }

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private Document buildDocument(String title, String category) {
        return Document.create(title, category, sampleXml(title), title + " summary.", "Test Author");
    }

    private String sampleXml(String title) {
        return """
               <?xml version="1.0" encoding="UTF-8"?>
               <document version="1.0">
                 <metadata><title>%s</title><category>Test</category></metadata>
                 <body>
                   <section id="s1">
                     <heading>Overview</heading>
                     <para>This is a test document about %s.</para>
                   </section>
                 </body>
               </document>
               """.formatted(title, title);
    }

    // -----------------------------------------------------------------------
    // CRUD
    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("save()")
    class Save {

        @Test
        @DisplayName("assigns a generated ID when document has no ID")
        void assignsIdOnSave() {
            Document doc = buildDocument("My Guide", "Guide");
            doc.setId(null);

            Document saved = service.save(doc);

            assertThat(saved.getId()).isNotNull().isNotBlank();
        }

        @Test
        @DisplayName("preserves caller-supplied ID")
        void preservesExistingId() {
            Document doc = buildDocument("My Guide", "Guide");
            doc.setId("fixed-id-123");

            Document saved = service.save(doc);

            assertThat(saved.getId()).isEqualTo("fixed-id-123");
        }

        @Test
        @DisplayName("sets createdAt and updatedAt timestamps on new document")
        void setsTimestamps() {
            Document doc = buildDocument("Timestamps Test", "Ref");

            Document saved = service.save(doc);

            assertThat(saved.getCreatedAt()).isNotNull();
            assertThat(saved.getUpdatedAt()).isNotNull();
        }
    }

    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("findById()")
    class FindById {

        @Test
        @DisplayName("returns the document when it exists")
        void returnsDocumentWhenPresent() {
            Document saved = service.save(buildDocument("Findable Doc", "Guide"));

            Optional<Document> found = service.findById(saved.getId());

            assertThat(found).isPresent();
            assertThat(found.get().getTitle()).isEqualTo("Findable Doc");
        }

        @Test
        @DisplayName("returns empty Optional for unknown ID")
        void returnsEmptyForUnknownId() {
            Optional<Document> found = service.findById("does-not-exist");

            assertThat(found).isEmpty();
        }
    }

    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("findAll()")
    class FindAll {

        @Test
        @DisplayName("includes the seeded sample documents")
        void includesSeedData() {
            List<Document> all = service.findAll();

            // The service seeds 3 documents in its constructor
            assertThat(all).hasSizeGreaterThanOrEqualTo(3);
        }

        @Test
        @DisplayName("includes newly saved documents")
        void includesNewDocuments() {
            int before = service.findAll().size();
            service.save(buildDocument("Extra Doc", "Guide"));

            assertThat(service.findAll()).hasSize(before + 1);
        }
    }

    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("findByCategory()")
    class FindByCategory {

        @Test
        @DisplayName("returns only documents matching the given category")
        void returnsMatchingCategory() {
            service.save(buildDocument("Alpha", "Tutorial"));
            service.save(buildDocument("Beta",  "Tutorial"));
            service.save(buildDocument("Gamma", "Reference"));

            List<Document> tutorials = service.findByCategory("Tutorial");

            assertThat(tutorials)
                    .isNotEmpty()
                    .allMatch(d -> "Tutorial".equalsIgnoreCase(d.getCategory()));
        }

        @Test
        @DisplayName("is case-insensitive")
        void caseInsensitive() {
            service.save(buildDocument("CaseTest", "Guide"));

            assertThat(service.findByCategory("guide")).isNotEmpty();
            assertThat(service.findByCategory("GUIDE")).isNotEmpty();
        }

        @Test
        @DisplayName("returns empty list when category does not exist")
        void emptyForUnknownCategory() {
            assertThat(service.findByCategory("NonExistentCategory1234")).isEmpty();
        }
    }

    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("search()")
    class Search {

        @Test
        @DisplayName("finds documents whose title contains the keyword")
        void matchesTitle() {
            service.save(buildDocument("Spring Boot Internals", "Architecture"));

            List<Document> results = service.search("Spring Boot");

            assertThat(results).extracting(Document::getTitle)
                    .contains("Spring Boot Internals");
        }

        @Test
        @DisplayName("finds documents whose summary contains the keyword")
        void matchesSummary() {
            Document doc = buildDocument("Hidden Title", "Guide");
            doc.setSummary("Advanced XSLT techniques for Eclipse help");
            service.save(doc);

            List<Document> results = service.search("XSLT");

            assertThat(results).extracting(Document::getTitle)
                    .contains("Hidden Title");
        }

        @Test
        @DisplayName("returns empty list when no document matches")
        void returnsEmptyOnNoMatch() {
            assertThat(service.search("xyzzy_unlikely_keyword_9999")).isEmpty();
        }
    }

    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("delete()")
    class Delete {

        @Test
        @DisplayName("returns true and removes the document")
        void deletesExistingDocument() {
            Document saved = service.save(buildDocument("To Delete", "Guide"));

            boolean deleted = service.delete(saved.getId());

            assertThat(deleted).isTrue();
            assertThat(service.findById(saved.getId())).isEmpty();
        }

        @Test
        @DisplayName("returns false for unknown ID")
        void returnsFalseForUnknownId() {
            assertThat(service.delete("ghost-id-9999")).isFalse();
        }
    }

    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("markRagIndexed()")
    class MarkRagIndexed {

        @Test
        @DisplayName("sets ragIndexed flag to true")
        void setsFlag() {
            Document doc = service.save(buildDocument("Index Me", "Guide"));
            assertThat(doc.isRagIndexed()).isFalse();

            service.markRagIndexed(doc.getId());

            assertThat(service.findById(doc.getId()))
                    .isPresent()
                    .get()
                    .extracting(Document::isRagIndexed)
                    .isEqualTo(true);
        }

        @Test
        @DisplayName("is a no-op for unknown ID (no exception thrown)")
        void silentNoOpForUnknownId() {
            assertThatCode(() -> service.markRagIndexed("unknown-id"))
                    .doesNotThrowAnyException();
        }
    }

    // -----------------------------------------------------------------------
    // XSLT Transformation
    // -----------------------------------------------------------------------

    @Nested
    @DisplayName("transformToHtml()")
    class TransformToHtml {

        @Test
        @DisplayName("produces HTML output containing the document title")
        void containsTitle() {
            Document doc = service.save(buildDocument("XSLT Demo Title", "Guide"));

            String html = service.transformToHtml(doc.getId());

            assertThat(html).contains("XSLT Demo Title");
        }

        @Test
        @DisplayName("produces an <article> root element")
        void producesArticleElement() {
            Document doc = service.save(buildDocument("Article Test", "Guide"));

            String html = service.transformToHtml(doc.getId());

            assertThat(html).contains("<article");
        }

        @Test
        @DisplayName("renders section headings as <h2>")
        void rendersHeadingsAsH2() {
            Document doc = service.save(buildDocument("Heading Test", "Guide"));

            String html = service.transformToHtml(doc.getId());

            assertThat(html).contains("<h2");
        }

        @Test
        @DisplayName("throws DocumentNotFoundException for unknown ID")
        void throwsForUnknownId() {
            assertThatThrownBy(() -> service.transformToHtml("unknown-id"))
                    .isInstanceOf(DocumentService.DocumentNotFoundException.class)
                    .hasMessageContaining("unknown-id");
        }

        @Test
        @DisplayName("throws XsltTransformException for malformed XML")
        void throwsForMalformedXml() {
            Document doc = Document.create(
                    "Broken XML", "Test",
                    "<<this is not valid XML>>",
                    "summary", "author");
            service.save(doc);

            assertThatThrownBy(() -> service.transformToHtml(doc.getId()))
                    .isInstanceOf(DocumentService.XsltTransformException.class);
        }
    }
}
