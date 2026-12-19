// Uninstall survey: if this extension is removed, Chrome opens https://kreativekoala.llc/uninstalled?p=<extension id>&v=<version>,
// a short "Sorry to see you go. What went wrong?" page. Setting the URL sends nothing; the page posts an answer only if the
// person presses Send there. Set on install/update and on browser startup.
(function () {
  'use strict';
  function setUninstallUrl() {
    try {
      var url = 'https://kreativekoala.llc/uninstalled?p=' + encodeURIComponent(chrome.runtime.id) +
        '&v=' + encodeURIComponent(chrome.runtime.getManifest().version);
      var r = chrome.runtime.setUninstallURL(url);
      if (r && typeof r.catch === 'function') r.catch(function () {});
    } catch (e) { /* never break the worker over this */ }
  }
  chrome.runtime.onInstalled.addListener(setUninstallUrl);
  chrome.runtime.onStartup.addListener(setUninstallUrl);
})();
