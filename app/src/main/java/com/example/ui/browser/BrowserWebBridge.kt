package com.example.ui.browser

import android.net.Uri
import android.webkit.CookieManager

internal object BrowserWebBridge {
    const val BRIDGE_NAME = "ReaderBridge"

    private val ALLOWED_HOST_MARKERS = listOf(
        "shinigami",
        "shngm.id",
        "nhentai",
        "doujin.desu",
        "doujindesu",
        "komiku.to",
        "voratoon",
        "mangaku.top",
        "cloudflare",
        "hcaptcha",
        "recaptcha",
        "gstatic.com",
        "accounts.google.com",
        "googleapis.com",
        "googleusercontent.com",
        "disqus.com",
        "discord.com",
        "github.com"
    )

    private val ALLOWED_DOMAIN_SUFFIXES = listOf(
        "shinigami.mx",
        "shinigami.to",
        "shinigami.asia",
        "shinigami.io",
        "shinigami.gg",
        "shngm.id",
        "nhentai.net",
        "nhentai.xxx",
        "nhentai.to",
        "doujin.desu.xxx",
        "doujindesu.tv",
        "doujindesu.xxx",
        "desu.xxx",
        "komiku.to",
        "voratoon.co",
        "voratoon.me",
        "voratoon.com",
        "mangaku.top",
        "cloudflare.com",
        "challenges.cloudflare.com",
        "hcaptcha.com",
        "recaptcha.net",
        "google.com",
        "accounts.google.com",
        "googleapis.com",
        "googleusercontent.com",
        "gstatic.com",
        "disqus.com",
        "discord.com",
        "github.com"
    )

    private val OAUTH_HOST_SUFFIXES = listOf(
        "accounts.google.com",
        "apis.google.com",
        "discord.com",
        "github.com",
        "disqus.com"
    )

    private val ALLOWED_JS_LIST: String = ALLOWED_DOMAIN_SUFFIXES.joinToString(", ") { "'$it'" }

    fun isOAuthPopupHost(url: String): Boolean {
        val host = extractHost(url) ?: return false
        return OAUTH_HOST_SUFFIXES.any { suffix ->
            host == suffix || host.endsWith(".$suffix")
        }
    }

    fun isAllowedNavigationHost(
        url: String,
        currentUrl: String,
        userApprovedHosts: Set<String>
    ): Boolean {
        val host = extractHost(url) ?: return false
        if (ALLOWED_HOST_MARKERS.any { marker -> host == marker || host.endsWith(".$marker") || host.contains(marker) }) {
            return isGenuineAllowedDomain(host)
        }
        if (userApprovedHosts.any { approved -> host == approved || host.endsWith(".$approved") }) {
            return true
        }
        val currentHost = extractHost(currentUrl)
        if (!currentHost.isNullOrBlank()) {
            val currentRoot = rootDomain(currentHost)
            val targetRoot = rootDomain(host)
            if (currentRoot.isNotBlank() && currentRoot == targetRoot) return true
        }
        return false
    }

    private fun isGenuineAllowedDomain(host: String): Boolean {
        val h = host.lowercase().trim()
        return ALLOWED_DOMAIN_SUFFIXES.any { suffix ->
            h == suffix || h.endsWith(".$suffix")
        }
    }

    fun extractHost(url: String): String? {
        return runCatching { Uri.parse(url).host?.lowercase()?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    fun extractHostLabel(url: String): String {
        val host = extractHost(url) ?: return "situs luar"
        return host.removePrefix("www.").take(26)
    }

    fun rootDomain(host: String): String {
        val parts = host.split('.').filter { it.isNotBlank() }
        return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else host
    }

    fun readMergedCookies(vararg urls: String): String {
        val cm = CookieManager.getInstance()
        return urls
            .filter { it.isNotBlank() }
            .mapNotNull { cm.getCookie(it) }
            .filter { it.isNotBlank() }
            .flatMap { it.split(";") }
            .map { it.trim() }
            .filter { it.contains("=") }
            .distinct()
            .joinToString("; ")
    }

    val SPA_AND_SHIELD_JS = """
        (function() {
          try {
            var getRoot = function(host) {
              var h = (host || '').toLowerCase().replace(/^www\./, '');
              var parts = h.split('.').filter(Boolean);
              return parts.length >= 2 ? parts.slice(-2).join('.') : h;
            };

            var isSafeHost = function(urlStr) {
              if (!urlStr) return false;
              try {
                var u = new URL(urlStr, location.href);
                if (u.protocol !== 'http:' && u.protocol !== 'https:') return false;
                var h = (u.hostname || '').toLowerCase();
                if (!h) return true;
                var curRoot = getRoot(location.hostname);
                var targetRoot = getRoot(h);
                if (curRoot && curRoot === targetRoot) return true;
                var allow = [$ALLOWED_JS_LIST];
                for (var i = 0; i < allow.length; i++) {
                  if (h === allow[i] || h.endsWith('.' + allow[i])) return true;
                }
                return false;
              } catch (e) {
                return false;
              }
            };

            var hasProtectedContext = function(el) {
              if (!el) return true;
              var tag = (el.tagName || '').toLowerCase();
              if (tag === 'header' || tag === 'nav' || tag === 'footer' || tag === 'html' || tag === 'body') return true;
              if (el.closest && el.closest('header, nav, footer')) return true;
              var text = ((el.innerText || '') + ' ' + (el.id || '') + ' ' + (el.className || '')).toLowerCase();
              if (/(age|18\+|verify|verif|captcha|turnstile|cloudflare|login|signin|sign-in|google|oauth|chapter|cookie|consent|search)/.test(text)) {
                if (!/(exoclick|popads|popcash|juicyads|trafficjunky|propeller|adsterra|clickadu|monetag|popunder)/.test(text)) {
                  return true;
                }
              }
              return false;
            };

            var hideFloatingAdEl = function(el, reason) {
              if (!el || el.getAttribute('data-reader-ad-hidden') === '1') return;
              el.setAttribute('data-reader-ad-hidden', '1');
              el.style.setProperty('display', 'none', 'important');
              el.style.setProperty('visibility', 'hidden', 'important');
              el.style.setProperty('pointer-events', 'none', 'important');
              if (window.ReaderBridge && reason) {
                window.ReaderBridge.onAdBlocked(reason);
              }
            };

            var adNetPattern = /(popads|popcash|popunder|exoclick|juicyads|trafficjunky|propellerads|hilltopads|adsterra|clickadu|monetag|floating[-_]?ad|sticky[-_]?ad|corner[-_]?ad|vignette|interstitial[-_]?ad|push[-_]?ad)/i;

            var cleanFloatingAds = function() {
              if (window.__readerShieldEnabled === false) return;
              try {
                var vw = window.innerWidth || document.documentElement.clientWidth || 360;
                var vh = window.innerHeight || document.documentElement.clientHeight || 640;
                var nodes = document.querySelectorAll('div, section, aside, a, iframe');
                for (var i = 0; i < nodes.length; i++) {
                  var el = nodes[i];
                  if (!el || el.getAttribute('data-reader-ad-hidden') === '1') continue;
                  var cs = window.getComputedStyle(el);
                  if (!cs) continue;
                  var pos = cs.position;
                  if (pos !== 'fixed' && pos !== 'sticky' && pos !== 'absolute') continue;

                  var z = parseInt(cs.zIndex, 10) || 0;
                  var rect = el.getBoundingClientRect();
                  if (rect.width < 20 || rect.height < 20) continue;

                  var isLarge = rect.width >= vw * 0.55 && rect.height >= vh * 0.55;
                  var op = parseFloat(cs.opacity);
                  var bg = (cs.backgroundColor || '').toLowerCase();
                  var isInvisible = (!isNaN(op) && op <= 0.15) ||
                    ((bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)') && (el.innerText || '').trim().length === 0 && !el.querySelector('img, video, input, button, form'));
                  if (isLarge && z >= 900 && isInvisible && !hasProtectedContext(el)) {
                    hideFloatingAdEl(el, 'Overlay iklan tak terlihat diblokir');
                    continue;
                  }

                  if (pos !== 'fixed' && pos !== 'sticky') continue;
                  if (hasProtectedContext(el)) continue;

                  var idClass = ((el.id || '') + ' ' + (el.className || ''));
                  var isKnownAdClass = adNetPattern.test(idClass);

                  var hasExternalTarget = false;
                  if (el.tagName === 'A' && el.href && !isSafeHost(el.href)) {
                    hasExternalTarget = true;
                  } else if (el.tagName === 'IFRAME' && el.src && !isSafeHost(el.src)) {
                    hasExternalTarget = true;
                  } else {
                    var innerIframe = el.querySelector && el.querySelector('iframe[src]');
                    if (innerIframe && innerIframe.src && !isSafeHost(innerIframe.src)) {
                      hasExternalTarget = true;
                    }
                    var innerLink = el.querySelector && el.querySelector('a[href]');
                    if (innerLink && innerLink.href && !isSafeHost(innerLink.href)) {
                      hasExternalTarget = true;
                    }
                  }

                  if ((isKnownAdClass && (z >= 10 || hasExternalTarget)) || (hasExternalTarget && z >= 50)) {
                    hideFloatingAdEl(el, 'Iklan melayang diblokir');
                  }
                }
              } catch (e) {}
            };

            window.__readerCleanFloatingAds = cleanFloatingAds;

            var emitMeta = function() {
              try {
                var c = document.querySelector('link[rel="canonical"]');
                var og = document.querySelector('meta[property="og:url"]');
                var ogTitle = document.querySelector('meta[property="og:title"]');
                var hint = (og && og.content) || (c && c.href) || '';
                var title = (ogTitle && ogTitle.content) || document.title || '';
                if (window.ReaderBridge) {
                  if (hint || title) window.ReaderBridge.onMetaHint(hint, title);
                  window.ReaderBridge.onUrlChanged(location.href, document.title || '');
                }
              } catch (e) {}
            };

            if (!window.__readerObserverInstalled) {
              window.__readerObserverInstalled = true;

              var origOpen = window.open;
              window.open = function(url) {
                if (window.__readerShieldEnabled === false) {
                  return origOpen ? origOpen.apply(this, arguments) : null;
                }
                var target = typeof url === 'string' ? url : '';
                if (target && isSafeHost(target)) {
                  if (/accounts\.google\.com|oauth|discord\.com\/oauth|github\.com\/login/i.test(target)) {
                    return origOpen ? origOpen.apply(this, arguments) : null;
                  }
                  location.href = target;
                  return window;
                }
                if (window.ReaderBridge) {
                  window.ReaderBridge.onAdBlocked('Popup iklan diblokir');
                }
                return null;
              };

              document.addEventListener('click', function(ev) {
                if (window.__readerShieldEnabled === false) return;
                var t = ev.target;
                var anchor = t && t.closest ? t.closest('a[href]') : null;
                if (!anchor) return;
                var href = anchor.getAttribute('href') || '';
                if (!href || href.charAt(0) === '#' || /^javascript:/i.test(href)) return;
                if (isSafeHost(href)) return;

                var isBlank = (anchor.getAttribute('target') || '').toLowerCase() === '_blank';
                var cs = window.getComputedStyle(anchor);
                var isOverlayLink = cs && (cs.position === 'fixed' || (cs.position === 'absolute' && (parseInt(cs.zIndex, 10) || 0) >= 500));
                if (isBlank || isOverlayLink) {
                  ev.preventDefault();
                  ev.stopPropagation();
                  if (window.ReaderBridge) {
                    var h = '';
                    try { h = new URL(href, location.href).hostname.replace(/^www\./, ''); } catch (e) {}
                    window.ReaderBridge.onAdBlocked(h ? ('Popup ke ' + h + ' diblokir') : 'Popup iklan diblokir');
                  }
                }
              }, true);

              var notify = function() {
                setTimeout(function() {
                  emitMeta();
                  cleanFloatingAds();
                }, 120);
              };
              var origPush = history.pushState;
              history.pushState = function() {
                var r = origPush.apply(this, arguments);
                notify();
                return r;
              };
              var origReplace = history.replaceState;
              history.replaceState = function() {
                var r = origReplace.apply(this, arguments);
                notify();
                return r;
              };
              window.addEventListener('popstate', notify);
              window.addEventListener('hashchange', notify);

              var host = (location.hostname || '').toLowerCase();
              if (host.indexOf('doujin') !== -1 && window.fetch) {
                var origFetch = window.fetch;
                window.fetch = function(input) {
                  try {
                    var u = typeof input === 'string' ? input : (input && input.url) || '';
                    if (u.indexOf('/api/manga/') !== -1 || u.indexOf('/api/chapters/') !== -1) {
                      if (window.ReaderBridge) window.ReaderBridge.onMetaHint(u, document.title || '');
                    }
                  } catch (e) {}
                  return origFetch.apply(this, arguments);
                };
              }

              var cleanTimer = null;
              var mo = new MutationObserver(function() {
                if (cleanTimer) return;
                cleanTimer = setTimeout(function() {
                  cleanTimer = null;
                  cleanFloatingAds();
                }, 350);
              });
              if (document.documentElement) {
                mo.observe(document.documentElement, { childList: true, subtree: true });
              }
            }

            emitMeta();
            cleanFloatingAds();
            setTimeout(cleanFloatingAds, 700);
          } catch (e) {}
        })();
    """.trimIndent()
}
