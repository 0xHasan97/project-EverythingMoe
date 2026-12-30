/* EverythingMoe — small scripts: mobile menu, scroll reveal, live release info */
(function () {
  "use strict";

  /* Mobile menu */
  var menuBtn = document.getElementById("menuBtn");
  var navLinks = document.getElementById("navLinks");
  if (menuBtn && navLinks) {
    menuBtn.addEventListener("click", function () {
      var open = navLinks.classList.toggle("open");
      menuBtn.setAttribute("aria-expanded", open ? "true" : "false");
    });
    navLinks.addEventListener("click", function () {
      navLinks.classList.remove("open");
      menuBtn.setAttribute("aria-expanded", "false");
    });
  }

  /* Scroll reveal */
  var items = document.querySelectorAll(".card, .dl-card, .stat, details, .install li");
  if ("IntersectionObserver" in window && items.length) {
    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (e) {
        if (e.isIntersecting) {
          e.target.classList.add("in");
          io.unobserve(e.target);
        }
      });
    }, { rootMargin: "0px 0px -40px 0px", threshold: 0.05 });
    items.forEach(function (el, i) {
      el.classList.add("reveal");
      el.style.transitionDelay = (i % 3) * 60 + "ms";
      io.observe(el);
    });
  }

  /* Latest release from the GitHub API (falls back to the static text) */
  function mb(bytes) {
    return (bytes / (1024 * 1024)).toFixed(bytes >= 100 * 1024 * 1024 ? 0 : 0) + " MB";
  }
  if (window.fetch) {
    fetch("https://api.github.com/repos/0xHasan97/project-EverythingMoe/releases/latest")
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (rel) {
        if (!rel || !rel.tag_name) return;
        var tag = rel.tag_name;
        var heroVer = document.getElementById("heroVersion");
        var relVer = document.getElementById("relVersion");
        if (heroVer) heroVer.textContent = tag;
        if (relVer) relVer.textContent = tag;
        var relDate = document.getElementById("relDate");
        if (relDate && rel.published_at) {
          var d = new Date(rel.published_at);
          relDate.textContent = "· " + d.toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
        }
        (rel.assets || []).forEach(function (a) {
          if (a.name === "EverythingMoe.apk") {
            var f = document.getElementById("sizeFull");
            if (f) f.textContent = mb(a.size);
          }
          if (a.name === "EverythingMoeLite.apk") {
            var l = document.getElementById("sizeLite");
            if (l) l.textContent = mb(a.size);
          }
          document.querySelectorAll('.js-size[data-asset="' + a.name + '"]').forEach(function (el) {
            el.textContent = mb(a.size);
          });
        });
      })
      .catch(function () { /* keep static text */ });
  }
})();
