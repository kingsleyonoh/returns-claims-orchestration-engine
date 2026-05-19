window.uiShell = function uiShell() {
  return {
    sidebarOpen: false,
    toggleSidebar() {
      this.sidebarOpen = !this.sidebarOpen;
    }
  };
};

function readClaimSavedFilters() {
  try {
    return JSON.parse(window.localStorage.getItem('rce.claims.savedFilters') || '[]');
  } catch (_error) {
    return [];
  }
}

function writeClaimSavedFilters(filters) {
  try {
    window.localStorage.setItem('rce.claims.savedFilters', JSON.stringify(filters));
  } catch (_error) {
    // localStorage can be unavailable in private contexts; the queue remains usable without it.
  }
}

function currentClaimFilter() {
  const query = window.location.search.replace(/^\?/, '');
  if (!query) {
    return null;
  }
  return { query, label: query.replaceAll('&', ' · ').replaceAll('=', ': ') };
}

function saveClaimFilter() {
  const filter = currentClaimFilter();
  if (!filter) {
    return readClaimSavedFilters();
  }
  const next = [filter, ...readClaimSavedFilters().filter((item) => item.query !== filter.query)].slice(0, 6);
  writeClaimSavedFilters(next);
  renderSavedFilterButtons(next);
  return next;
}

function renderSavedFilterButtons(filters) {
  const container = document.getElementById('saved-filter-buttons');
  if (!container) {
    return;
  }
  container.innerHTML = '';
  filters.forEach((filter) => {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'rounded-full border border-cyan-300/30 px-3 py-2 text-sm text-cyan-100';
    button.textContent = filter.label;
    button.addEventListener('click', () => window.location.assign(`/claims?${filter.query}`));
    container.appendChild(button);
  });
}

function focusClaimRow(index, state) {
  const rows = Array.from(document.querySelectorAll('[data-claim-row]'));
  if (rows.length === 0) {
    return;
  }
  state.focusedIndex = (index + rows.length) % rows.length;
  rows[state.focusedIndex].focus();
}

window.claimsQueue = function claimsQueue() {
  return {
    savedFilters: [],
    focusedIndex: -1,
    init() {
      this.savedFilters = readClaimSavedFilters();
      renderSavedFilterButtons(this.savedFilters);
    },
    saveCurrentFilter() {
      this.savedFilters = saveClaimFilter();
    },
    loadSavedFilter(query) {
      window.location.assign(`/claims?${query}`);
    },
    focusFilters() {
      document.querySelector('#claims-filter-form select, #claims-filter-form input')?.focus();
    },
    focusNext() {
      focusClaimRow(this.focusedIndex + 1, this);
    },
    focusPrevious() {
      focusClaimRow(this.focusedIndex - 1, this);
    },
    openFocused() {
      const active = document.activeElement?.closest?.('[data-claim-row]');
      if (active?.dataset.href) {
        window.location.assign(active.dataset.href);
      }
    }
  };
};

document.addEventListener('DOMContentLoaded', () => {
  const state = { focusedIndex: -1 };
  renderSavedFilterButtons(readClaimSavedFilters());
  document.querySelector('[data-save-filter]')?.addEventListener('click', saveClaimFilter);
  document.addEventListener('keydown', (event) => {
    if (!document.querySelector('[data-claims-triage]')) {
      return;
    }
    if (event.key === 's') {
      event.preventDefault();
      saveClaimFilter();
    } else if (event.key === 'ArrowDown') {
      event.preventDefault();
      focusClaimRow(state.focusedIndex + 1, state);
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      focusClaimRow(state.focusedIndex - 1, state);
    } else if (event.key === 'Enter') {
      const active = document.activeElement?.closest?.('[data-claim-row]');
      if (active?.dataset.href) {
        window.location.assign(active.dataset.href);
      }
    } else if (event.key === '/') {
      event.preventDefault();
      document.querySelector('#claims-filter-form select, #claims-filter-form input')?.focus();
    }
  });
});
