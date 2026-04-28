/**
 * DocAssist Frontend SPA
 * Plain ES6+ JavaScript — no framework dependency.
 *
 * Architecture:
 *  - API module handles all fetch calls to the Java REST API
 *  - View functions render data into the DOM
 *  - Event listeners wire up user interactions
 */

'use strict';

// ============================================================
// API Module
// ============================================================
const API = {
  base: '',  // same-origin; Java serves the frontend

  async getDocuments(params = {}) {
    const qs = new URLSearchParams(params).toString();
    return this._fetch(`/api/documents${qs ? '?' + qs : ''}`);
  },

  async getDocument(id) {
    return this._fetch(`/api/documents/${id}`);
  },

  async getDocumentHtml(id) {
    const res = await fetch(`/api/documents/${id}/html`);
    if (!res.ok) throw new Error('Failed to load document');
    return res.text();
  },

  async createDocument(data) {
    return this._fetch('/api/documents', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(data)
    });
  },

  async deleteDocument(id) {
    const res = await fetch(`/api/documents/${id}`, { method: 'DELETE' });
    if (!res.ok && res.status !== 204) throw new Error('Delete failed');
    return true;
  },

  async triggerIndex(id) {
    return this._fetch(`/api/documents/${id}/index`, { method: 'POST' });
  },

  async queryRag(question, category, topK) {
    return this._fetch('/api/rag/query', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ question, category, topK: Number(topK) })
    });
  },

  async checkRagHealth() {
    try {
      return await this._fetch('/api/rag/health');
    } catch {
      return { ragServiceAvailable: false };
    }
  },

  async _fetch(url, options = {}) {
    const res = await fetch(url, options);
    if (!res.ok) {
      const err = await res.json().catch(() => ({ message: res.statusText }));
      throw new Error(err.message || 'Request failed');
    }
    return res.json();
  }
};

// ============================================================
// State
// ============================================================
const state = {
  documents: [],
  currentDocId: null
};

// ============================================================
// Navigation
// ============================================================
function showView(viewId) {
  document.querySelectorAll('.view').forEach(v => v.classList.remove('active'));
  document.querySelectorAll('.nav-btn').forEach(b => b.classList.remove('active'));

  document.getElementById(`view-${viewId}`)?.classList.add('active');
  document.querySelector(`[data-view="${viewId}"]`)?.classList.add('active');
}

// ============================================================
// RAG Health Check
// ============================================================
async function updateRagStatus() {
  const dot  = document.getElementById('statusDot');
  const text = document.getElementById('statusText');

  const health = await API.checkRagHealth();
  if (health.ragServiceAvailable) {
    dot.className  = 'status-dot ok';
    text.textContent = 'AI Ready';
  } else {
    dot.className  = 'status-dot error';
    text.textContent = 'AI Offline';
  }
}

// ============================================================
// Browse View
// ============================================================
async function loadDocuments(params = {}) {
  const grid = document.getElementById('docGrid');
  grid.innerHTML = '<div class="loading"><div class="spinner"></div><span>Loading...</span></div>';

  try {
    const docs = await API.getDocuments(params);
    state.documents = docs;
    renderDocGrid(docs);
    populateCategoryFilters(docs);
  } catch (e) {
    grid.innerHTML = `<p style="color:var(--color-danger)">Failed to load documents: ${e.message}</p>`;
  }
}

function renderDocGrid(docs) {
  const grid = document.getElementById('docGrid');
  if (!docs.length) {
    grid.innerHTML = '<p style="color:var(--color-text-muted);grid-column:1/-1">No documents found.</p>';
    return;
  }
  grid.innerHTML = docs.map(doc => `
    <div class="doc-card" data-id="${doc.id}" role="button" tabindex="0"
         aria-label="Open ${doc.title}">
      <div class="doc-card-meta">
        <span class="badge badge-category">${escHtml(doc.category)}</span>
        ${doc.ragIndexed ? '<span class="badge badge-indexed">AI Indexed</span>' : ''}
      </div>
      <div class="doc-card-title">${escHtml(doc.title)}</div>
      ${doc.summary ? `<div class="doc-card-summary">${escHtml(doc.summary)}</div>` : ''}
      <div class="doc-card-footer">
        ${doc.author ? escHtml(doc.author) + ' &middot; ' : ''}
        v${escHtml(doc.version || '1.0')}
      </div>
    </div>
  `).join('');

  grid.querySelectorAll('.doc-card').forEach(card => {
    card.addEventListener('click', () => openDocument(card.dataset.id));
    card.addEventListener('keydown', e => e.key === 'Enter' && openDocument(card.dataset.id));
  });
}

function populateCategoryFilters(docs) {
  const categories = [...new Set(docs.map(d => d.category))].sort();
  [document.getElementById('categoryFilter'), document.getElementById('askCategoryFilter')]
    .forEach(sel => {
      const current = sel.value;
      sel.innerHTML = '<option value="">All Categories</option>' +
        categories.map(c => `<option value="${c}"${c === current ? ' selected' : ''}>${escHtml(c)}</option>`).join('');
    });
}

// ============================================================
// Document Viewer
// ============================================================
async function openDocument(id) {
  state.currentDocId = id;
  showView('document');

  const container = document.getElementById('docContent');
  container.innerHTML = '<div class="loading"><div class="spinner"></div><span>Loading...</span></div>';

  try {
    const html = await API.getDocumentHtml(id);
    container.innerHTML = html;
  } catch (e) {
    container.innerHTML = `<p style="color:var(--color-danger)">Failed to render document: ${e.message}</p>`;
  }
}

async function deleteCurrentDoc() {
  if (!state.currentDocId) return;
  if (!confirm('Delete this document? This cannot be undone.')) return;

  try {
    await API.deleteDocument(state.currentDocId);
    showToast('Document deleted.', 'success');
    state.currentDocId = null;
    showView('browse');
    loadDocuments();
  } catch (e) {
    showToast('Delete failed: ' + e.message, 'error');
  }
}

async function reindexCurrentDoc() {
  if (!state.currentDocId) return;
  try {
    const res = await API.triggerIndex(state.currentDocId);
    showToast(res.success ? 'Re-indexed successfully.' : 'Index request sent (RAG may be offline).', 'success');
  } catch (e) {
    showToast('Re-index failed: ' + e.message, 'error');
  }
}

// ============================================================
// Ask AI View
// ============================================================
async function submitQuestion() {
  const question = document.getElementById('questionInput').value.trim();
  if (!question) return;

  const category = document.getElementById('askCategoryFilter').value;
  const topK     = document.getElementById('topK').value || 3;

  const answerContainer = document.getElementById('answerContainer');
  const askLoading      = document.getElementById('askLoading');
  const askBtn          = document.getElementById('askBtn');

  answerContainer.style.display = 'none';
  askLoading.style.display      = 'flex';
  askBtn.disabled = true;

  try {
    const response = await API.queryRag(question, category || null, topK);
    renderAnswer(response);
  } catch (e) {
    showToast('Query failed: ' + e.message, 'error');
  } finally {
    askLoading.style.display = 'none';
    askBtn.disabled = false;
  }
}

function renderAnswer(response) {
  document.getElementById('answerText').textContent = response.answer;
  document.getElementById('modelBadge').textContent = response.modelUsed || 'rag';

  const sourcesList = document.getElementById('sourcesList');
  if (response.sources && response.sources.length) {
    sourcesList.innerHTML = response.sources.map(s => `
      <div class="source-item">
        <div class="source-title">
          ${escHtml(s.documentTitle || 'Unknown document')}
          <span class="source-score">${(s.score * 100).toFixed(0)}% match</span>
        </div>
        <div class="source-snippet">${escHtml(truncate(s.chunkText, 160))}</div>
      </div>
    `).join('');
    document.getElementById('sourcesContainer').style.display = 'block';
  } else {
    document.getElementById('sourcesContainer').style.display = 'none';
  }

  document.getElementById('answerContainer').style.display = 'block';
}

// ============================================================
// Create Document View
// ============================================================
async function submitCreateForm(e) {
  e.preventDefault();
  const status = document.getElementById('createStatus');
  status.className = 'form-status';
  status.textContent = '';

  const doc = {
    title:      document.getElementById('docTitle').value.trim(),
    category:   document.getElementById('docCategory').value.trim(),
    author:     document.getElementById('docAuthor').value.trim(),
    summary:    document.getElementById('docSummary').value.trim(),
    xmlContent: document.getElementById('docXml').value.trim()
  };

  if (!doc.title || !doc.category || !doc.xmlContent) {
    status.className = 'form-status error';
    status.textContent = 'Title, category, and XML content are required.';
    return;
  }

  const btn = e.target.querySelector('[type=submit]');
  btn.disabled = true;
  btn.textContent = 'Saving...';

  try {
    const saved = await API.createDocument(doc);
    status.className = 'form-status success';
    status.textContent = `Document "${saved.title}" saved${saved.ragIndexed ? ' and indexed for AI search.' : '.'}`;
    e.target.reset();
    loadDocuments(); // refresh list
  } catch (err) {
    status.className = 'form-status error';
    status.textContent = 'Save failed: ' + err.message;
  } finally {
    btn.disabled = false;
    btn.textContent = 'Save & Index Document';
  }
}

function fillSampleXml() {
  document.getElementById('docXml').value =
`<?xml version="1.0" encoding="UTF-8"?>
<document version="1.0">
  <metadata>
    <title>My New Document</title>
    <category>Guide</category>
    <author>Your Name</author>
    <version>1.0</version>
  </metadata>
  <body>
    <section id="intro">
      <heading>Introduction</heading>
      <para>Write your introduction paragraph here.</para>
    </section>
    <section id="details">
      <heading>Details</heading>
      <para>Detailed content goes here.</para>
      <list>
        <item>First point</item>
        <item>Second point</item>
      </list>
    </section>
  </body>
</document>`;
}

// ============================================================
// Toast Notification
// ============================================================
let toastTimer = null;
function showToast(message, type = 'info') {
  const toast = document.getElementById('toast');
  toast.textContent = message;
  toast.className   = `toast ${type} show`;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toast.classList.remove('show'), 3500);
}

// ============================================================
// Utilities
// ============================================================
function escHtml(str) {
  if (!str) return '';
  return str.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;')
            .replace(/"/g,'&quot;').replace(/'/g,'&#039;');
}

function truncate(str, len) {
  if (!str) return '';
  return str.length > len ? str.slice(0, len) + '...' : str;
}

// ============================================================
// Bootstrap
// ============================================================
document.addEventListener('DOMContentLoaded', () => {

  // Navigation
  document.querySelectorAll('.nav-btn').forEach(btn => {
    btn.addEventListener('click', () => showView(btn.dataset.view));
  });

  // Browse view
  document.getElementById('searchBtn').addEventListener('click', () => {
    const q        = document.getElementById('searchInput').value.trim();
    const category = document.getElementById('categoryFilter').value;
    loadDocuments(q ? { q } : (category ? { category } : {}));
  });
  document.getElementById('searchInput').addEventListener('keydown', e => {
    if (e.key === 'Enter') document.getElementById('searchBtn').click();
  });
  document.getElementById('categoryFilter').addEventListener('change', () => {
    document.getElementById('searchBtn').click();
  });

  // Document viewer
  document.getElementById('backBtn').addEventListener('click', () => showView('browse'));
  document.getElementById('deleteDocBtn').addEventListener('click', deleteCurrentDoc);
  document.getElementById('indexBtn').addEventListener('click', reindexCurrentDoc);

  // Ask AI
  document.getElementById('askBtn').addEventListener('click', submitQuestion);
  document.getElementById('questionInput').addEventListener('keydown', e => {
    if (e.key === 'Enter' && e.ctrlKey) submitQuestion();
  });

  // Create form
  document.getElementById('createForm').addEventListener('submit', submitCreateForm);
  document.getElementById('fillSampleBtn').addEventListener('click', fillSampleXml);

  // Initial load
  loadDocuments();
  updateRagStatus();
  setInterval(updateRagStatus, 30000); // re-check every 30s
});
