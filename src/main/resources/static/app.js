// Every page works without this file. It adds the level editor, drag and drop, and button feedback.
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
  if (button) { button.disabled = true; button.classList.add('busy'); }
});
addEventListener('pageshow', () => {
  for (const button of document.querySelectorAll('button.busy')) { button.disabled = false; button.classList.remove('busy'); }
});
