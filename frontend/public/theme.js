// Runs before first paint so a dark-mode visitor never sees a white flash. A file, not inline, to satisfy the CSP.
(function () {
  var saved = null;
  try { saved = JSON.parse(localStorage.getItem('ichnion-theme')).state.theme; } catch (e) { /* first visit */ }
  var dark = saved === 'dark' || (saved !== 'light' && matchMedia('(prefers-color-scheme: dark)').matches);
  document.documentElement.classList.toggle('dark', dark);
})();
