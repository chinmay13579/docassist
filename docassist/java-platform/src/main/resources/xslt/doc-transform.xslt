<?xml version="1.0" encoding="UTF-8"?>
<!--
  DocAssist XSLT 3.0 Stylesheet
  Transforms the DocAssist XML document schema into a styled HTML5 fragment.
  Processor: Saxon-HE 12 (bundled with the Java platform)
-->
<xsl:stylesheet version="3.0"
    xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
    xmlns:xs="http://www.w3.org/2001/XMLSchema"
    exclude-result-prefixes="xs">

  <xsl:output method="html" version="5" encoding="UTF-8" indent="yes"/>

  <!-- ================================================================
       Root template — wraps the output in an <article> element
       ================================================================ -->
  <xsl:template match="/document">
    <article class="doc-article">
      <!-- Document title from metadata -->
      <header class="doc-header">
        <h1 class="doc-title"><xsl:value-of select="metadata/title"/></h1>
        <div class="doc-meta">
          <span class="doc-category"><xsl:value-of select="metadata/category"/></span>
          <xsl:if test="metadata/author">
            <span class="doc-author">By <xsl:value-of select="metadata/author"/></span>
          </xsl:if>
          <xsl:if test="metadata/version">
            <span class="doc-version">v<xsl:value-of select="metadata/version"/></span>
          </xsl:if>
        </div>
      </header>

      <!-- Table of contents (auto-generated from section headings) -->
      <xsl:if test="count(body/section) > 1">
        <nav class="doc-toc" aria-label="Table of contents">
          <h2>Contents</h2>
          <ol>
            <xsl:for-each select="body/section">
              <li>
                <a href="#{@id}"><xsl:value-of select="heading"/></a>
              </li>
            </xsl:for-each>
          </ol>
        </nav>
      </xsl:if>

      <!-- Body sections -->
      <xsl:apply-templates select="body/section"/>
    </article>
  </xsl:template>

  <!-- ================================================================
       Section
       ================================================================ -->
  <xsl:template match="section">
    <section class="doc-section">
      <xsl:if test="@id">
        <xsl:attribute name="id"><xsl:value-of select="@id"/></xsl:attribute>
      </xsl:if>
      <xsl:apply-templates/>
    </section>
  </xsl:template>

  <!-- ================================================================
       Headings
       ================================================================ -->
  <xsl:template match="heading">
    <h2 class="doc-section-heading"><xsl:apply-templates/></h2>
  </xsl:template>

  <!-- ================================================================
       Paragraphs
       ================================================================ -->
  <xsl:template match="para">
    <p><xsl:apply-templates/></p>
  </xsl:template>

  <!-- ================================================================
       Lists
       ================================================================ -->
  <xsl:template match="list">
    <ul class="doc-list">
      <xsl:apply-templates select="item"/>
    </ul>
  </xsl:template>

  <xsl:template match="item">
    <li><xsl:apply-templates/></li>
  </xsl:template>

  <!-- ================================================================
       Code blocks
       ================================================================ -->
  <xsl:template match="code">
    <pre class="doc-code">
      <code>
        <xsl:if test="@language">
          <xsl:attribute name="class">language-<xsl:value-of select="@language"/></xsl:attribute>
        </xsl:if>
        <xsl:value-of select="."/>
      </code>
    </pre>
  </xsl:template>

  <!-- ================================================================
       Note / callout
       ================================================================ -->
  <xsl:template match="note">
    <aside class="doc-note">
      <xsl:if test="@type">
        <span class="doc-note-type"><xsl:value-of select="@type"/></span>
      </xsl:if>
      <xsl:apply-templates/>
    </aside>
  </xsl:template>

  <!-- ================================================================
       Inline emphasis
       ================================================================ -->
  <xsl:template match="em">
    <em><xsl:apply-templates/></em>
  </xsl:template>

  <xsl:template match="strong">
    <strong><xsl:apply-templates/></strong>
  </xsl:template>

  <xsl:template match="inline-code">
    <code class="doc-inline-code"><xsl:apply-templates/></code>
  </xsl:template>

</xsl:stylesheet>
