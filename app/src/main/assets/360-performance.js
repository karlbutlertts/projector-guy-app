(() => {
  if (document.getElementById('pg-360-performance')) return;
  const style = document.createElement('style');
  style.id = 'pg-360-performance';
  style.textContent = `
    #sidebar .side-item, #stage .chip, #stage .card, #stage .card-art { transition:none !important; }
    #stage .row, #stage .hero, .ent-panel-lock, .ent-lock-badge { animation:none !important; }
    #stage .card:focus-visible, #stage .card.nav-focus { transform:none !important; }
    #stage .rail, #stage .grid { scroll-behavior:auto !important; }
    html.pg-360-background *, html.pg-360-background *::before, html.pg-360-background *::after { animation-play-state:paused !important; }
  `;
  document.head.appendChild(style);
})();
