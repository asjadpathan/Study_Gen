import DOMPurify from 'dompurify';

const escapeHtml = (str) =>
  str
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');

const formatInline = (text) => {
  const escaped = escapeHtml(text);
  return escaped
    .replace(/`([^`]+)`/g, '<code class="inlineCode">$1</code>')
    .replace(/\*\*(.*?)\*\*/g, '<strong>$1</strong>')
    .replace(/(^|[^*])\*([^*]+)\*(?!\*)/g, '$1<em>$2</em>')
    .replace(/\[x\]/gi, '☑ ')
    .replace(/\[ \]/g, '☐ ');
};

/**
 * Converts Markdown (headings, lists, fenced code blocks, bold, italic, inline code)
 * into sanitized HTML safe for rendering with dangerouslySetInnerHTML.
 */
export const renderSanitizedMarkdown = (markdown) => {
  if (!markdown) return '';

  const normalized = String(markdown).replace(/\r\n/g, '\n');
  const codeBlockRegex = /```([a-zA-Z0-9_-]*)\n([\s\S]*?)```/g;
  const htmlSegments = [];
  let lastIndex = 0;
  let match;

  const processTextSegment = (segment) => {
    const lines = segment
      .split('\n')
      .map((line) => line.trimEnd())
      .filter((line) => line.trim() !== '#');

    let inUl = false;
    let inOl = false;

    const closeLists = () => {
      if (inUl) {
        htmlSegments.push('</ul>');
        inUl = false;
      }
      if (inOl) {
        htmlSegments.push('</ol>');
        inOl = false;
      }
    };

    for (const line of lines) {
      const trimmed = line.trim();
      if (!trimmed) {
        closeLists();
        continue;
      }

      if (trimmed.startsWith('#### ')) {
        closeLists();
        htmlSegments.push(`<h4>${formatInline(trimmed.slice(5))}</h4>`);
      } else if (trimmed.startsWith('### ')) {
        closeLists();
        htmlSegments.push(`<h3>${formatInline(trimmed.slice(4))}</h3>`);
      } else if (trimmed.startsWith('## ')) {
        closeLists();
        htmlSegments.push(`<h2>${formatInline(trimmed.slice(3))}</h2>`);
      } else if (trimmed.startsWith('# ')) {
        closeLists();
        htmlSegments.push(`<h2>${formatInline(trimmed.slice(2))}</h2>`);
      } else if (/^[-*]\s+/.test(trimmed)) {
        if (inOl) {
          htmlSegments.push('</ol>');
          inOl = false;
        }
        if (!inUl) {
          htmlSegments.push('<ul>');
          inUl = true;
        }
        htmlSegments.push(`<li>${formatInline(trimmed.replace(/^[-*]\s+/, ''))}</li>`);
      } else if (/^\d+\.\s+/.test(trimmed)) {
        if (inUl) {
          htmlSegments.push('</ul>');
          inUl = false;
        }
        if (!inOl) {
          htmlSegments.push('<ol>');
          inOl = true;
        }
        htmlSegments.push(`<li>${formatInline(trimmed.replace(/^\d+\.\s+/, ''))}</li>`);
      } else {
        closeLists();
        htmlSegments.push(`<p>${formatInline(trimmed)}</p>`);
      }
    }

    closeLists();
  };

  while ((match = codeBlockRegex.exec(normalized)) !== null) {
    if (match.index > lastIndex) {
      processTextSegment(normalized.slice(lastIndex, match.index));
    }
    const codeContent = escapeHtml(match[2].trimEnd());
    htmlSegments.push(`<pre><code>${codeContent}</code></pre>`);
    lastIndex = match.index + match[0].length;
  }

  if (lastIndex < normalized.length) {
    processTextSegment(normalized.slice(lastIndex));
  }

  return DOMPurify.sanitize(htmlSegments.join('\n'));
};
