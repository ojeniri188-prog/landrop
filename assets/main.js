(function () {
  'use strict';

  var root = document.documentElement;

  /* theme ------------------------------------------------------------ */
  var THEME_KEY = 'landrop-theme';
  var metaTheme = document.querySelector('meta[name="theme-color"]');
  var themeToggle = document.getElementById('themeToggle');

  function applyTheme(theme) {
    root.dataset.theme = theme;
    if (metaTheme) metaTheme.setAttribute('content', theme === 'light' ? '#F8F5EE' : '#050D0B');
    if (themeToggle) {
      var next = theme === 'light' ? '深色' : '浅色';
      themeToggle.setAttribute('aria-label', '切换为' + next + '主题');
      themeToggle.setAttribute('title', '切换为' + next + '主题');
    }
  }

  function currentTheme() {
    return root.dataset.theme === 'light' ? 'light' : 'dark';
  }

  applyTheme(currentTheme());

  if (themeToggle) {
    themeToggle.addEventListener('click', function () {
      var next = currentTheme() === 'light' ? 'dark' : 'light';
      applyTheme(next);
      try { localStorage.setItem(THEME_KEY, next); } catch (e) {}
    });
  }

  /* header shadow ---------------------------------------------------- */
  var header = document.getElementById('siteHeader');
  function onScroll() {
    if (!header) return;
    header.classList.toggle('scrolled', window.scrollY > 8);
  }
  onScroll();
  window.addEventListener('scroll', onScroll, { passive: true });

  /* reveal on scroll ------------------------------------------------- */
  var revealItems = Array.prototype.slice.call(document.querySelectorAll('.reveal'));
  var reduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  if (reduced || !('IntersectionObserver' in window)) {
    revealItems.forEach(function (el) { el.classList.add('in'); });
  } else {
    var observer = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (entry.isIntersecting) {
          entry.target.classList.add('in');
          observer.unobserve(entry.target);
        }
      });
    }, { threshold: 0.12, rootMargin: '0px 0px -6% 0px' });
    revealItems.forEach(function (el) { observer.observe(el); });
  }

  /* FAQ: one open at a time ----------------------------------------- */
  var faqs = Array.prototype.slice.call(document.querySelectorAll('.faq-item'));
  faqs.forEach(function (item) {
    item.addEventListener('toggle', function () {
      if (!item.open) return;
      faqs.forEach(function (other) {
        if (other !== item) other.open = false;
      });
    });
  });

  /* copy SHA --------------------------------------------------------- */
  function fallbackCopy(text) {
    var area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.opacity = '0';
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try { ok = document.execCommand('copy'); } catch (e) {}
    document.body.removeChild(area);
    return ok;
  }

  Array.prototype.slice.call(document.querySelectorAll('.copy-btn[data-copy]')).forEach(function (btn) {
    btn.addEventListener('click', function () {
      var value = btn.getAttribute('data-copy') || '';
      var label = btn.querySelector('span');
      var done = function () {
        if (!label) return;
        var old = label.getAttribute('data-label') || label.textContent;
        label.setAttribute('data-label', old);
        label.textContent = '已复制';
        window.setTimeout(function () {
          label.textContent = label.getAttribute('data-label') || old;
        }, 1600);
      };
      if (navigator.clipboard && window.isSecureContext) {
        navigator.clipboard.writeText(value).then(done).catch(function () {
          if (fallbackCopy(value)) done();
        });
      } else if (fallbackCopy(value)) {
        done();
      }
    });
  });

  /* download feedback ----------------------------------------------- */
  Array.prototype.slice.call(document.querySelectorAll('a[href$=".apk"], a[href$=".exe"], a[href$=".zip"]')).forEach(function (link) {
    link.addEventListener('click', function () {
      var span = link.querySelector('span');
      if (!span || span.dataset.busy === '1') return;
      var old = span.textContent;
      span.dataset.busy = '1';
      span.textContent = '开始下载…';
      window.setTimeout(function () {
        span.textContent = old;
        span.dataset.busy = '0';
      }, 2400);
    });
  });

  /* footer year ----------------------------------------------------- */
  var year = document.getElementById('year');
  if (year) year.textContent = String(new Date().getFullYear());
})();