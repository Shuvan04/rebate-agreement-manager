// Every page works without this file. It adds the level editor, live comparison, drag and drop, and button feedback.

// Group amounts the Indian way once they are typed: 1200000 becomes 12,00,000. The server accepts both.
document.addEventListener('focusout', event => {
  if (!event.target.matches('[data-amount]')) return;
  const [, whole, paise = ''] = event.target.value.replaceAll(',', '').trim().match(/^(\d+)(\.\d+)?$/) ?? [];
  if (whole) event.target.value = whole.replace(/(\d)(?=(\d\d)+\d$)/g, '$1,') + paise;
});

const compare = document.querySelector('[data-compare]');
if (compare) {
  const results = document.querySelector('[data-results]');
  let timer, request;
  compare.querySelector('button').hidden = true;
  compare.addEventListener('submit', event => { event.preventDefault(); update(); });
  compare.addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(update, 150); });

  // The server works out every rebate, so this shows its answer instead of repeating the rules here.
  async function update() {
    request?.abort();
    if (!compare.elements.amount.value.trim()) {
      results.classList.remove('loading');
      results.innerHTML = '<p class="muted">Enter an amount to compare.</p>';
      return;
    }
    const current = request = new AbortController();
    results.classList.add('loading');
    try {
      const response = await fetch(`${location.pathname}?${new URLSearchParams(new FormData(compare))}`, { signal: current.signal });
      const page = new DOMParser().parseFromString(await response.text(), 'text/html');
      results.innerHTML = page.querySelector('[data-results]').innerHTML;
    } catch (error) {
      if (error.name === 'AbortError') return;
      results.innerHTML = '<p class="notice notice-error">Could not compare. Check that the app is running, then reload the page.</p>';
    }
    results.classList.remove('loading');
  }
}

const levels = document.querySelector('[data-levels]');
if (levels) {
  const blank = levels.lastElementChild.cloneNode(true);
  const add = levels.parentElement.querySelector('[data-add]');
  const refresh = () => {
    for (const button of levels.querySelectorAll('[data-remove]')) button.hidden = levels.children.length === 1;
  };
  add.hidden = false;
  // The empty row is only needed without this script, unless it is the only one a new form has to fill in.
  if (levels.children.length > 2) levels.lastElementChild.remove();
  refresh();
  add.addEventListener('click', () => {
    levels.append(blank.cloneNode(true));
    levels.lastElementChild.querySelector('input').focus();
    refresh();
  });
  levels.addEventListener('click', event => {
    if (event.target.closest('[data-remove]')) { event.target.closest('.level').remove(); refresh(); }
  });
}

for (const drop of document.querySelectorAll('[data-drop]')) {
  const input = drop.querySelector('input');
  const name = drop.querySelector('[data-file-name]');
  const prompt = name.textContent;
  const refresh = () => {
    name.textContent = input.files[0]?.name ?? prompt;
    drop.classList.toggle('filled', input.files.length > 0);
    input.setCustomValidity(input.files[0]?.size > 2_000_000 ? 'Choose a file smaller than 2 MB.' : '');
  };
  input.addEventListener('change', refresh);
  drop.addEventListener('dragover', event => { event.preventDefault(); drop.classList.add('over'); });
  drop.addEventListener('dragleave', () => drop.classList.remove('over'));
  drop.addEventListener('drop', event => {
    event.preventDefault();
    drop.classList.remove('over');
    if (event.dataTransfer.files.length) { input.files = event.dataTransfer.files; refresh(); }
  });
}

// Show progress and stop double submits. Undone if the browser restores the page with Back.
document.addEventListener('submit', event => {
  const button = event.target.querySelector('button:not([type=button])');
  if (button && !event.defaultPrevented) { button.disabled = true; button.classList.add('busy'); }
});
addEventListener('pageshow', () => {
  for (const button of document.querySelectorAll('button.busy')) { button.disabled = false; button.classList.remove('busy'); }
});
