const state = { user: null, languages: [], books: [], translations: [] };
let tables = [];
let routeBound = false;
let activityBound = false;
let idleTimer = null;
let lastActivity = Date.now();
let lastPing = 0;
let batchPoll = null;

const caps = {
  edit: () => ["Admin", "Editor", "Reviewer"].includes(state.user?.role),
  publish: () => ["Admin", "Reviewer"].includes(state.user?.role),
  admin: () => state.user?.role === "Admin"
};

function esc(value) {
  return String(value ?? "").replace(/[&<>"']/g, (ch) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  }[ch]));
}

function statusLabel(status) {
  return t(status) || status;
}

function toast(message, ok = true) {
  const el = document.createElement("div");
  el.className = `toast align-items-center text-bg-${ok ? "success" : "danger"} border-0`;
  el.setAttribute("role", "status");
  el.innerHTML = `<div class="d-flex"><div class="toast-body"></div><button type="button" class="btn-close btn-close-white me-2 m-auto" data-bs-dismiss="toast"></button></div>`;
  el.querySelector(".toast-body").textContent = message;
  document.getElementById("toasts").appendChild(el);
  bootstrap.Toast.getOrCreateInstance(el, { delay: 4500 }).show();
  el.addEventListener("hidden.bs.toast", () => el.remove());
}

function fail(error) {
  toast(error.message || String(error), false);
}

let dialogLocked = false;

function dialog() {
  return bootstrap.Modal.getOrCreateInstance(document.getElementById("dialog"));
}

// locked: el diálogo no se cierra con Esc, con clic afuera ni con la X (cambio de contraseña obligatorio).
function setDialogLocked(locked) {
  const el = document.getElementById("dialog");
  if (dialogLocked === locked && bootstrap.Modal.getInstance(el)) return;
  bootstrap.Modal.getInstance(el)?.dispose();
  dialogLocked = locked;
  new bootstrap.Modal(el, locked ? { backdrop: "static", keyboard: false } : {});
  el.querySelector(".btn-close").classList.toggle("d-none", locked);
}

function openDialog(title, bodyHtml, buttons, options = {}) {
  setDialogLocked(Boolean(options.locked));
  document.getElementById("dialog-title").textContent = title;
  document.getElementById("dialog-body").innerHTML = bodyHtml;
  const footer = document.getElementById("dialog-footer");
  footer.replaceChildren();
  buttons.forEach((item) => {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "btn " + (item.className || "btn-primary");
    button.textContent = item.label;
    if (item.dismiss) button.setAttribute("data-bs-dismiss", "modal");
    if (item.onClick) button.addEventListener("click", item.onClick);
    footer.appendChild(button);
  });
  dialog().show();
}

function closeDialog() {
  dialog().hide();
}

function field(label, html) {
  return `<label class="form-label">${esc(label)}</label>${html}`;
}

function destroyTables() {
  tables.forEach((table) => {
    try { table.destroy(); } catch { /* already gone */ }
  });
  tables = [];
}

function mountTables() {
  if (typeof DataTable !== "function") return;
  document.querySelectorAll("table.js-dt").forEach((table) => {
    tables.push(new DataTable(table, {
      pageLength: 25,
      order: [],
      language: panelLang === "en" ? {} : {
        search: "Buscar:",
        lengthMenu: "Mostrar _MENU_",
        info: "_START_–_END_ de _TOTAL_",
        infoEmpty: t("empty"),
        zeroRecords: t("empty"),
        paginate: { next: "›", previous: "‹" }
      }
    }));
  });
}

function setView(title, html) {
  if (batchPoll) {
    clearTimeout(batchPoll);
    batchPoll = null;
  }
  destroyTables();
  document.getElementById("page-title").textContent = title;
  document.getElementById("view").innerHTML = html;
  document.querySelectorAll("#navigation .nav-link").forEach((link) => {
    link.classList.toggle("active", link.dataset.route === location.hash.split("/")[1]);
  });
}

async function catalog() {
  [state.languages, state.books, state.translations] = await Promise.all([
    api.get("/api/admin/languages"),
    api.get("/api/admin/books"),
    api.get("/api/admin/translations")
  ]);
}

function languageOptions(selected) {
  return state.languages.map((item) =>
    `<option value="${item.id}" ${item.id === selected ? "selected" : ""}>${esc(item.code)} · ${esc(item.nativeName)}</option>`).join("");
}

function bookOptions(selected) {
  return state.books.map((item) =>
    `<option value="${item.id}" ${item.id === selected ? "selected" : ""}>${esc(item.nameKo)} · ${esc(item.nameEn)}</option>`).join("");
}

function translationOptions(selected) {
  return state.translations.map((item) =>
    `<option value="${item.id}" ${item.id === selected ? "selected" : ""}>${esc(item.code)} · ${esc(item.name)}</option>`).join("");
}

function markedHtml(text, notes, spans = []) {
  text = String(text || "");
  const red = spans.filter((s) => Number.isInteger(s.start) && Number.isInteger(s.length) && s.start >= 0 && s.length > 0 && s.start + s.length <= text.length).sort((a, b) => a.start - b.start);
  const styled = (start, end) => {
    let html = "", cursor = start;
    for (const span of red) {
      const a = Math.max(cursor, span.start), b = Math.min(end, span.start + span.length);
      if (a >= b) continue;
      html += esc(text.slice(cursor, a)) + `<span class="word-red">${esc(text.slice(a, b))}</span>`;
      cursor = b;
    }
    return html + esc(text.slice(cursor, end));
  };
  let html = "", cursor = 0;
  for (const match of text.matchAll(/\{\{fn:(\d+)\}\}/g)) {
    html += styled(cursor, match.index);
    const number = match[1];
    const note = (notes || []).find((item) => item.number === Number(number));
    const rtl = note && (note.lang === "he" || note.lang === "mixed") ? ' dir="rtl"' : "";
    html += `<sup class="fn" data-fn="${number}"${rtl}>${number}</sup>`;
    cursor = match.index + match[0].length;
  }
  return html + styled(cursor, text.length);
}

function hebrewScript(text) {
  return /[\u0590-\u05FF\u0700-\u074F]/.test(text || "");
}

function verseBlock(verse, options) {
  const notes = verse.footnotes || [];
  const originalHebrew = hebrewScript(verse.originalText);
  const originalDir = originalHebrew ? ' lang="he" dir="rtl"' : "";
  const readonly = options.readonly ? "readonly" : "";
  return `<article class="verse-block" ${options.attr}>
    <div class="verse-line">
      <span class="verse-no">${verse.verseEnd > verse.number ? `${verse.number}–${verse.verseEnd}` : verse.number}.</span>
      <div>
        <div class="verse-label">${esc(t("original"))}</div>
        <div class="script marked${originalHebrew ? " he" : ""}"${originalDir}>${markedHtml(verse.originalText, notes, (verse.redText || []).filter((s) => s.anchor === "original"))}</div>
        <textarea class="form-control verse-input script${originalHebrew ? " he" : ""}" data-field="${options.originalField}"${originalDir} ${readonly}>${esc(verse.originalText || "")}</textarea>
      </div>
    </div>
    <div class="verse-line">
      <span class="verse-no"></span>
      <div>
        <div class="verse-label">${esc(t("translation"))}</div>
        <div class="script marked">${markedHtml(verse.text, notes, (verse.redText || []).filter((s) => s.anchor === "translation"))}</div>
        <textarea class="form-control verse-input script" data-field="${options.textField}" ${readonly}>${esc(verse.text || "")}</textarea>
      </div>
    </div>
    ${options.actions || ""}
  </article>`;
}

function bindVerseEditors(root, notesFor) {
  root.querySelectorAll(".verse-block").forEach((block) => {
    const notes = notesFor(block) || [];
    bindNotes(block, notes);
    block.querySelectorAll("textarea").forEach((area) => {
      area.addEventListener("input", () => {
        const marked = area.parentElement.querySelector(".marked");
        marked.innerHTML = markedHtml(area.value, notes);
        const hebrew = area.dataset.field.startsWith("original") && hebrewScript(area.value);
        marked.classList.toggle("he", hebrew);
        area.classList.toggle("he", hebrew);
        if (hebrew) {
          marked.setAttribute("lang", "he");
          marked.setAttribute("dir", "rtl");
          area.setAttribute("lang", "he");
          area.setAttribute("dir", "rtl");
        }
        bindNotes(area.parentElement, notes);
      });
    });
  });
}

function bindNotes(root, notes) {
  root.querySelectorAll(".fn").forEach((node) => {
    node.addEventListener("click", () => {
      const note = (notes || []).find((item) => item.number === Number(node.dataset.fn));
      const content = note?.content || "";
      const rtl = note && (note.lang === "he" || note.lang === "mixed");
      openDialog(`${t("footnote")} ${node.dataset.fn}`,
        `<p class="script ${rtl ? "he" : ""}" ${rtl ? 'lang="he" dir="rtl"' : ""}>${esc(content)}</p><p class="text-secondary small mb-0">${esc(note?.anchor || "")} · ${esc(note?.lang || "")}</p>`,
        [{ label: t("close"), className: "btn-secondary", dismiss: true }]);
    });
  });
}

async function renderDashboard() {
  const data = await api.get("/api/admin/dashboard");
  const last = data.lastPublished
    ? `${esc(data.lastPublished.code)} v${data.lastPublished.version} · ${new Date(data.lastPublished.createdAt).toLocaleString()}`
    : "—";
  setView(t("dashboard"), `
    <div class="row g-3">
      ${card(t("translations"), data.translations)}
      ${card(t("languages"), data.languages)}
      ${card(t("verses"), data.verses)}
      ${card(t("devices"), data.activeDevices)}
    </div>
    <div class="card mt-3"><div class="card-body">
      <h3 class="h6">${esc(t("lastPublish"))}</h3>
      <p class="mb-3">${last}</p>
      <div class="table-responsive"><table class="table table-sm js-dt">
        <thead><tr><th>${esc(t("code"))}</th><th>${esc(t("version"))}</th><th>${esc(t("downloads"))}</th><th>${esc(t("when"))}</th></tr></thead>
        <tbody>${(data.downloads || []).map((row) => `<tr><td>${esc(row.code)}</td><td>${row.version}</td><td>${row.downloadCount}</td><td>${esc(new Date(row.createdAt).toLocaleString())}</td></tr>`).join("")}</tbody>
      </table></div>
    </div></div>`);
  mountTables();
}

function card(label, value) {
  return `<div class="col-6 col-lg-3"><div class="card"><div class="card-body"><div class="text-secondary">${esc(label)}</div><div class="fs-3">${esc(value)}</div></div></div></div>`;
}

async function renderLanguages() {
  await catalog();
  setView(t("languages"), `
    <div class="mb-3">${caps.edit() ? `<button class="btn btn-primary" id="new-language" type="button">${esc(t("create"))}</button>` : ""}</div>
    <div class="card"><div class="card-body table-responsive"><table class="table js-dt">
      <thead><tr><th>${esc(t("code"))}</th><th>${esc(t("name"))}</th><th>${esc(t("nativeName"))}</th><th>${esc(t("direction"))}</th><th>${esc(t("status"))}</th><th></th></tr></thead>
      <tbody>${state.languages.map((item) => `<tr>
        <td>${esc(item.code)}</td><td>${esc(item.name)}</td><td class="script">${esc(item.nativeName)}</td><td>${esc(item.textDirection)}</td>
        <td>${item.isActive ? esc(t("active")) : esc(t("inactive"))}</td>
        <td>${caps.edit() ? `<button class="btn btn-sm btn-outline-primary" data-edit="${item.id}" type="button">${esc(t("edit"))}</button>` : ""}</td>
      </tr>`).join("")}</tbody>
    </table></div></div>`);
  mountTables();
  document.getElementById("new-language")?.addEventListener("click", () => languageDialog());
}

function languageDialog(item) {
  openDialog(item ? t("edit") : t("create"), `
    ${field(t("code"), `<input id="f-code" class="form-control mb-3" value="${esc(item?.code || "")}" ${item ? "readonly" : ""}>`)}
    ${field(t("name"), `<input id="f-name" class="form-control mb-3" value="${esc(item?.name || "")}">`)}
    ${field(t("nativeName"), `<input id="f-native" class="form-control mb-3 script" value="${esc(item?.nativeName || "")}">`)}
    ${field(t("direction"), `<select id="f-dir" class="form-select mb-3"><option value="ltr">ltr</option><option value="rtl" ${item?.textDirection === "rtl" ? "selected" : ""}>rtl</option></select>`)}
    <div class="form-check"><input id="f-active" class="form-check-input" type="checkbox" ${item?.isActive !== false ? "checked" : ""}><label class="form-check-label" for="f-active">${esc(t("active"))}</label></div>`,
    [
      { label: t("cancel"), className: "btn-secondary", dismiss: true },
      ...(item && caps.admin() ? [{ label: t("delete"), className: "btn-outline-danger", onClick: () => removeLanguage(item.id) }] : []),
      { label: t("save"), onClick: () => saveLanguage(item?.id) }
    ]);
}

async function saveLanguage(id) {
  const body = {
    code: document.getElementById("f-code").value,
    name: document.getElementById("f-name").value,
    nativeName: document.getElementById("f-native").value,
    textDirection: document.getElementById("f-dir").value,
    isActive: document.getElementById("f-active").checked
  };
  try {
    if (id) await api.put(`/api/admin/languages/${id}`, body);
    else await api.post("/api/admin/languages", body);
    closeDialog();
    toast(t("saved"));
    renderLanguages();
  } catch (error) { fail(error); }
}

async function removeLanguage(id) {
  try {
    await api.del(`/api/admin/languages/${id}`);
    closeDialog();
    toast(t("deleted"));
    renderLanguages();
  } catch (error) { fail(error); }
}

async function renderTranslations(id) {
  await catalog();
  if (id) return renderTranslation(Number(id));
  setView(t("translations"), `
    <div class="mb-3">${caps.edit() ? `<button class="btn btn-primary" id="new-translation" type="button">${esc(t("create"))}</button>` : ""}</div>
    <div class="card"><div class="card-body table-responsive"><table class="table js-dt">
      <thead><tr><th>${esc(t("code"))}</th><th>${esc(t("name"))}</th><th>${esc(t("language"))}</th><th>${esc(t("status"))}</th><th>${esc(t("version"))}</th><th></th></tr></thead>
      <tbody>${state.translations.map((item) => `<tr>
        <td>${esc(item.code)}</td><td class="script">${esc(item.name)}</td><td>${esc(item.language)}</td>
        <td>${esc(statusLabel(item.status))}</td><td>${item.version}</td>
        <td><a class="btn btn-sm btn-outline-primary" href="#/translations/${item.id}">${esc(t("edit"))}</a></td>
      </tr>`).join("")}</tbody>
    </table></div></div>`);
  mountTables();
  document.getElementById("new-translation")?.addEventListener("click", () => translationDialog());
}

function translationDialog() {
  openDialog(t("create"), `
    ${field(t("language"), `<select id="f-lang" class="form-select mb-3">${languageOptions()}</select>`)}
    ${field(t("code"), `<input id="f-code" class="form-control mb-3" value="">`)}
    ${field(t("name"), `<input id="f-name" class="form-control mb-3 script">`)}
    ${field(t("abbreviation"), `<input id="f-abbr" class="form-control mb-3">`)}
    ${field(t("originalLanguage"), `<select id="f-orig" class="form-select mb-3"><option value="grc">grc</option><option value="he">he</option><option value="mixed">mixed</option></select>`)}
    <div class="form-check mb-3"><input id="f-has" class="form-check-input" type="checkbox" checked><label class="form-check-label" for="f-has">${esc(t("hasOriginal"))}</label></div>
    ${field(t("license"), `<input id="f-license" class="form-control mb-3">`)}`,
    [
      { label: t("cancel"), className: "btn-secondary", dismiss: true },
      { label: t("save"), onClick: saveTranslation }
    ]);
}

async function saveTranslation() {
  try {
    const created = await api.post("/api/admin/translations", {
      languageId: Number(document.getElementById("f-lang").value),
      code: document.getElementById("f-code").value,
      name: document.getElementById("f-name").value,
      abbreviation: document.getElementById("f-abbr").value,
      originalLanguage: document.getElementById("f-orig").value,
      hasOriginalText: document.getElementById("f-has").checked,
      license: document.getElementById("f-license").value
    });
    closeDialog();
    location.hash = `#/translations/${created.id}`;
  } catch (error) { fail(error); }
}

async function renderTranslation(id) {
  const item = state.translations.find((row) => row.id === id);
  if (!item) {
    setView(t("translations"), `<p>${esc(t("empty"))}</p>`);
    return;
  }
  setView(item.code, `
    <div class="card"><div class="card-body">
      <p><span class="badge text-bg-secondary">${esc(statusLabel(item.status))}</span> <span class="ms-2">${esc(t("version"))} ${item.version}</span></p>
      ${field(t("language"), `<select id="f-lang" class="form-select mb-3" ${caps.edit() ? "" : "disabled"}>${languageOptions(item.languageId)}</select>`)}
      ${field(t("name"), `<input id="f-name" class="form-control mb-3 script" value="${esc(item.name)}" ${caps.edit() ? "" : "readonly"}>`)}
      ${field(t("abbreviation"), `<input id="f-abbr" class="form-control mb-3" value="${esc(item.abbreviation || "")}" ${caps.edit() ? "" : "readonly"}>`)}
      ${field(t("description"), `<textarea id="f-desc" class="form-control mb-3" rows="3" ${caps.edit() ? "" : "readonly"}>${esc(item.description || "")}</textarea>`)}
      ${field(t("license"), `<input id="f-license" class="form-control mb-3" value="${esc(item.license || "")}" ${caps.edit() ? "" : "readonly"}>`)}
      ${field(t("originalLanguage"), `<select id="f-orig" class="form-select mb-3" ${caps.edit() ? "" : "disabled"}>${["grc", "he", "mixed"].map((code) => `<option ${item.originalLanguage === code ? "selected" : ""}>${code}</option>`).join("")}</select>`)}
      <div class="form-check mb-3"><input id="f-has" class="form-check-input" type="checkbox" ${item.hasOriginalText ? "checked" : ""} ${caps.edit() ? "" : "disabled"}><label class="form-check-label" for="f-has">${esc(t("hasOriginal"))}</label></div>
      <div class="d-flex flex-wrap gap-2">
        ${caps.edit() ? `<button class="btn btn-primary" id="save-translation" type="button">${esc(t("save"))}</button>` : ""}
        ${caps.admin() && item.version === 0 ? `<button class="btn btn-outline-danger" id="delete-translation" type="button">${esc(t("delete"))}</button>` : ""}
        ${caps.edit() && item.status === "draft" ? `<button class="btn btn-outline-primary" id="to-review" type="button">${esc(t("sendReview"))}</button>` : ""}
        ${caps.publish() && item.status === "review" ? `<button class="btn btn-outline-secondary" id="to-draft" type="button">${esc(t("returnDraft"))}</button><button class="btn btn-success" id="publish" type="button">${esc(t("publish"))}</button>` : ""}
        <button class="btn btn-outline-secondary" id="export-json" type="button">${esc(t("exportJson"))}</button>
        <button class="btn btn-outline-secondary" id="export-csv" type="button">${esc(t("exportCsv"))}</button>
      </div>
    </div></div>
    <div class="card"><div class="card-body">
      <h3 class="h6">${esc(t("exportDocx"))}</h3>
      <div class="row g-2">
        <div class="col-md-6"><select id="docx-book" class="form-select">${bookOptions()}</select></div>
        <div class="col-md-3"><input id="docx-chapter" class="form-control" type="number" min="1" value="1"></div>
        <div class="col-md-3"><button class="btn btn-outline-primary w-100" id="export-docx" type="button">${esc(t("exportDocx"))}</button></div>
      </div>
    </div></div>`);
  document.getElementById("save-translation")?.addEventListener("click", () => updateTranslation(item));
  document.getElementById("delete-translation")?.addEventListener("click", async () => {
    try {
      await api.del(`/api/admin/translations/${item.id}`);
      toast(t("deleted"));
      location.hash = "#/translations";
    } catch (error) { fail(error); }
  });
  document.getElementById("to-review")?.addEventListener("click", () => workflow(item.id, "review"));
  document.getElementById("to-draft")?.addEventListener("click", () => workflow(item.id, "draft"));
  document.getElementById("publish")?.addEventListener("click", () => publishDialog(item.id));
  document.getElementById("export-json")?.addEventListener("click", () => download(`/api/admin/translations/${item.id}/export?format=json`, `${item.code}.json`));
  document.getElementById("export-csv")?.addEventListener("click", () => download(`/api/admin/translations/${item.id}/export?format=csv`, `${item.code}.csv`));
  document.getElementById("export-docx")?.addEventListener("click", () => {
    const bookId = document.getElementById("docx-book").value;
    const chapter = document.getElementById("docx-chapter").value;
    const book = state.books.find((row) => row.id === Number(bookId));
    download(`/api/admin/translations/${item.id}/books/${bookId}/chapters/${chapter}/docx`, `${book?.nameKo || "chapter"}_${chapter}장.docx`);
  });
}

async function updateTranslation(item) {
  try {
    await api.put(`/api/admin/translations/${item.id}`, {
      languageId: Number(document.getElementById("f-lang").value),
      code: item.code,
      name: document.getElementById("f-name").value,
      abbreviation: document.getElementById("f-abbr").value,
      description: document.getElementById("f-desc").value,
      license: document.getElementById("f-license").value,
      originalLanguage: document.getElementById("f-orig").value,
      hasOriginalText: document.getElementById("f-has").checked
    });
    toast(t("saved"));
    renderTranslations(String(item.id));
  } catch (error) { fail(error); }
}

async function workflow(id, status) {
  try {
    await api.post(`/api/admin/translations/${id}/workflow`, { status });
    toast(t("saved"));
    renderTranslations(String(id));
  } catch (error) { fail(error); }
}

function publishDialog(id) {
  openDialog(t("publish"), `
    ${field(t("changelog"), `<textarea id="f-log" class="form-control mb-3" rows="3"></textarea>`)}
    <div class="form-check"><input id="f-notify" class="form-check-input" type="checkbox"><label class="form-check-label" for="f-notify">${esc(t("notify"))}</label></div>`,
    [
      { label: t("cancel"), className: "btn-secondary", dismiss: true },
      { label: t("publish"), className: "btn-success", onClick: () => publish(id) }
    ]);
}

async function publish(id) {
  try {
    await api.post(`/api/admin/translations/${id}/publish`, {
      changelog: document.getElementById("f-log").value,
      notify: document.getElementById("f-notify").checked
    });
    closeDialog();
    toast(t("publishedOk"));
    renderTranslations(String(id));
  } catch (error) { fail(error); }
}

async function download(path, filename) {
  try {
    const response = await api.request(path, { raw: true });
    const blob = await response.blob();
    const url = URL.createObjectURL(blob);
    const link = document.createElement("a");
    link.href = url;
    link.download = filename;
    link.click();
    URL.revokeObjectURL(url);
  } catch (error) { fail(error); }
}

async function renderBooks() {
  await catalog();
  setView(t("books"), `
    <div class="card"><div class="card-body table-responsive"><table class="table js-dt">
      <thead><tr><th>#</th><th>${esc(t("testament"))}</th><th>${esc(t("abbreviation"))}</th><th>English</th><th>한국어</th><th>${esc(t("chapters"))}</th><th></th></tr></thead>
      <tbody>${state.books.map((item) => `<tr>
        <td>${item.number}</td><td>${esc(item.testament)}</td><td>${esc(item.abbreviation)}</td>
        <td>${esc(item.nameEn)}</td><td class="script">${esc(item.nameKo)}</td><td>${item.chaptersCount}</td>
        <td>${caps.admin() ? `<button class="btn btn-sm btn-outline-primary" data-book="${item.id}" type="button">${esc(t("edit"))}</button>` : ""}</td>
      </tr>`).join("")}</tbody>
    </table></div></div>`);
  mountTables();
}

function bookDialog(item) {
  openDialog(item.nameKo, `
    ${field("English", `<input id="f-en" class="form-control mb-3" value="${esc(item.nameEn)}">`)}
    ${field("한국어", `<input id="f-ko" class="form-control mb-3 script" value="${esc(item.nameKo)}">`)}
    ${field(t("abbreviation"), `<input id="f-abbr" class="form-control mb-3" value="${esc(item.abbreviation)}">`)}
    ${field(t("testament"), `<select id="f-test" class="form-select mb-3"><option ${item.testament === "OT" ? "selected" : ""}>OT</option><option ${item.testament === "NT" ? "selected" : ""}>NT</option></select>`)}
    ${field(t("chapters"), `<input id="f-count" class="form-control" type="number" min="1" max="200" value="${item.chaptersCount}">`)}`,
    [
      { label: t("cancel"), className: "btn-secondary", dismiss: true },
      { label: t("save"), onClick: () => saveBook(item.id) }
    ]);
}

async function saveBook(id) {
  try {
    await api.put(`/api/admin/books/${id}`, {
      nameEn: document.getElementById("f-en").value,
      nameKo: document.getElementById("f-ko").value,
      abbreviation: document.getElementById("f-abbr").value,
      testament: document.getElementById("f-test").value,
      chaptersCount: Number(document.getElementById("f-count").value)
    });
    closeDialog();
    toast(t("saved"));
    renderBooks();
  } catch (error) { fail(error); }
}

async function renderVerses() {
  await catalog();
  const params = new URLSearchParams(location.hash.split("?")[1] || "");
  setView(t("verses"), `
    <div class="card"><div class="card-body">
      <div class="row g-2 align-items-end">
        <div class="col-md-3">${field(t("translations"), `<select id="v-tr" class="form-select">${translationOptions(Number(params.get("translationId")))}</select>`)}</div>
        <div class="col-md-3">${field(t("book"), `<select id="v-book" class="form-select">${bookOptions(Number(params.get("bookId")))}</select>`)}</div>
        <div class="col-md-2">${field(t("chapter"), `<input id="v-ch" class="form-control" type="number" min="1" value="${esc(params.get("chapter") || "1")}">`)}</div>
        <div class="col-md-2">${field(t("search"), `<input id="v-q" class="form-control" value="${esc(params.get("q") || "")}">`)}</div>
        <div class="col-md-2"><button class="btn btn-primary w-100" id="v-load" type="button">${esc(t("search"))}</button></div>
      </div>
    </div></div>
    <div id="verse-results"></div>`);
  document.getElementById("v-load").addEventListener("click", loadVerses);
  if (state.translations.length) loadVerses();
}

async function loadVerses() {
  const translationId = document.getElementById("v-tr").value;
  const bookId = document.getElementById("v-book").value;
  const chapter = document.getElementById("v-ch").value;
  const q = document.getElementById("v-q").value.trim();
  const query = new URLSearchParams({ translationId, bookId, chapter, pageSize: "200" });
  if (q) query.set("q", q);
  try {
    const page = await api.get("/api/admin/verses?" + query.toString());
    const host = document.getElementById("verse-results");
    host.innerHTML = `
      <div class="card"><div class="card-body">
        <div class="d-flex justify-content-between mb-3">
          <span>${page.total}</span>
          ${caps.edit() ? `<button class="btn btn-outline-primary btn-sm" id="new-verse" type="button">${esc(t("newVerse"))}</button>` : ""}
        </div>
        <div class="verse-sheet">${page.items.length ? page.items.map((item) => verseBlock(item, {
          attr: `data-id="${item.id}"`,
          originalField: "original",
          textField: "text",
          readonly: !caps.edit(),
          actions: caps.edit() ? `<div class="verse-actions"><button class="btn btn-sm btn-primary" data-save="${item.id}" type="button">${esc(t("save"))}</button> <button class="btn btn-sm btn-outline-secondary" data-notes="${item.id}" type="button">${esc(t("notes"))} ${item.footnoteCount}</button></div>` : ""
        })).join("") : `<p class="mb-0">${esc(t("empty"))}</p>`}</div>
      </div></div>`;
    bindVerseEditors(host, (block) => page.items.find((item) => String(item.id) === block.dataset.id)?.footnotes);
    host.querySelectorAll("[data-save]").forEach((button) => button.addEventListener("click", () => saveVerse(button.dataset.save)));
    host.querySelectorAll("[data-notes]").forEach((button) => button.addEventListener("click", () => editNotes(button.dataset.notes)));
    document.getElementById("new-verse")?.addEventListener("click", () => newVerse(translationId, bookId, chapter));
  } catch (error) { fail(error); }
}

async function saveVerse(id) {
  const row = document.querySelector(`.verse-block[data-id="${id}"]`);
  try {
    const detail = await api.get(`/api/admin/verses/${id}`);
    const result = await api.put(`/api/admin/verses/${id}`, {
      text: row.querySelector('[data-field="text"]').value,
      originalText: row.querySelector('[data-field="original"]').value,
      footnotes: detail.footnotes
    });
    toast(t("saved"));
    if (result.warnings?.length) toast(result.warnings.join("\n"), false);
  } catch (error) { fail(error); }
}

async function editNotes(id) {
  const detail = await api.get(`/api/admin/verses/${id}`);
  const rows = (detail.footnotes || []).map((note, index) => `
    <div class="border rounded p-2 mb-2">
      <div class="row g-2">
        <div class="col-2"><input class="form-control" data-n="${index}" data-k="number" value="${note.number}"></div>
        <div class="col-3"><select class="form-select" data-n="${index}" data-k="anchor"><option ${note.anchor === "original" ? "selected" : ""}>original</option><option ${note.anchor === "translation" ? "selected" : ""}>translation</option></select></div>
        <div class="col-3"><select class="form-select" data-n="${index}" data-k="lang">${["ko", "en", "es", "grc", "he", "mixed"].map((lang) => `<option ${note.lang === lang ? "selected" : ""}>${lang}</option>`).join("")}</select></div>
        <div class="col-12"><textarea class="form-control script ${note.lang === "he" ? "he" : ""}" data-n="${index}" data-k="content" dir="${note.lang === "he" ? "rtl" : "ltr"}">${esc(note.content)}</textarea></div>
      </div>
    </div>`).join("");
  openDialog(t("notes"), rows || `<p>${esc(t("empty"))}</p>`, [
    { label: t("cancel"), className: "btn-secondary", dismiss: true },
    { label: t("save"), onClick: () => saveNotes(id, detail) }
  ]);
}

async function saveNotes(id, detail) {
  const footnotes = (detail.footnotes || []).map((note, index) => ({
    number: Number(document.querySelector(`[data-n="${index}"][data-k="number"]`).value),
    anchor: document.querySelector(`[data-n="${index}"][data-k="anchor"]`).value,
    lang: document.querySelector(`[data-n="${index}"][data-k="lang"]`).value,
    content: document.querySelector(`[data-n="${index}"][data-k="content"]`).value,
    position: note.position
  }));
  const row = document.querySelector(`.verse-block[data-id="${id}"]`);
  try {
    await api.put(`/api/admin/verses/${id}`, {
      text: row?.querySelector('[data-field="text"]')?.value || detail.text,
      originalText: row?.querySelector('[data-field="original"]')?.value || detail.originalText,
      footnotes
    });
    closeDialog();
    toast(t("saved"));
    loadVerses();
  } catch (error) { fail(error); }
}

function newVerse(translationId, bookId, chapter) {
  openDialog(t("newVerse"), `
    ${field(t("number"), `<input id="f-num" class="form-control mb-3" type="number" min="1" value="1">`)}
    ${field(t("original"), `<textarea id="f-original" class="form-control mb-3 script" rows="3"></textarea>`)}
    ${field(t("translation"), `<textarea id="f-text" class="form-control script" rows="3"></textarea>`)}`,
    [
      { label: t("cancel"), className: "btn-secondary", dismiss: true },
      { label: t("save"), onClick: async () => {
        try {
          await api.post("/api/admin/verses", {
            translationId: Number(translationId),
            bookId: Number(bookId),
            chapter: Number(chapter),
            number: Number(document.getElementById("f-num").value),
            originalText: document.getElementById("f-original").value,
            text: document.getElementById("f-text").value,
            footnotes: []
          });
          closeDialog();
          toast(t("saved"));
          loadVerses();
        } catch (error) { fail(error); }
      } }
    ]);
}

async function renderImport(id) {
  await catalog();
  const prepared = state.translations.filter((item) => item.autoPublish);
  const edition = prepared.find((item) => item.id === Number(id));
  setView(edition ? edition.name : t("import"), `
    ${prepared.length ? `<div class="d-flex flex-wrap gap-2 mb-3">
      ${prepared.map((item) => `<a class="btn ${item === edition ? "btn-primary" : "btn-outline-primary"}" href="#/import/${item.id}">${esc(item.name)}</a>`).join("")}
    </div>` : ""}
    <div class="card" ${edition ? "hidden" : ""}><div class="card-body">
      <div class="row g-2">
        <div class="col-md-4">${field(t("translations"), `<select id="i-tr" class="form-select">${translationOptions(edition?.id)}</select>`)}</div>
        <div class="col-md-5">${field(t("file"), `<input id="i-file" class="form-control" type="file" accept=".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document">`)}</div>
        <div class="col-md-3 d-flex align-items-end"><button class="btn btn-primary w-100" id="i-preview" type="button">${esc(t("preview"))}</button></div>
      </div>
      <p class="text-secondary small mb-0 mt-2">${esc(t("importHelp"))}</p>
    </div></div>
    <div id="import-result"></div>
    <div class="card"><div class="card-body">
      <h3 class="h6">${esc(t(edition ? "importUpload" : "batch"))}</h3>
      <div class="row g-2">
        <div class="col-md-4" ${edition ? "hidden" : ""}>${field(t("mode"), importModes("i-mode"))}</div>
        <div class="col-md-5">${field(t("file"), `<input id="i-batch" class="form-control" type="file" multiple accept=".docx,.zip">`)}</div>
        <div class="col-md-3 d-flex align-items-end"><button class="btn btn-outline-primary w-100" id="i-queue" type="button">${esc(t(edition ? "importUpload" : "batch"))}</button></div>
      </div>
      ${!edition ? `<p class="small text-secondary mb-0 mt-2">${esc(t("importBatchHelp"))}</p>` : ""}
      ${edition && caps.publish() ? `<p class="small text-secondary mt-2 mb-0">${esc(t("importAutomatic"))}</p>` : ""}
      <div class="progress mt-3" role="progressbar" aria-label="${esc(t("progress"))}" aria-valuemin="0" aria-valuemax="100" aria-valuenow="0"><div id="i-bar" class="progress-bar" style="width:0%"></div></div>
      <div id="i-jobs" class="table-responsive mt-3"></div>
    </div></div>`);
  document.getElementById("i-preview").addEventListener("click", previewDocx);
  document.getElementById("i-queue").addEventListener("click", queueBatch);
  if (edition) document.getElementById("i-mode").value = "replace";
  const translation = document.getElementById("i-tr");
  const file = document.getElementById("i-file");
  const batch = document.getElementById("i-batch");
  const preview = document.getElementById("i-preview");
  const queue = document.getElementById("i-queue");
  const host = document.getElementById("import-result");
  const updateControls = () => {
    preview.disabled = !translation.value || !file.files.length || preview.dataset.busy === "true";
    queue.disabled = !translation.value || !batch.files.length || queue.dataset.busy === "true";
  };
  const clearPreview = () => {
    host.replaceChildren();
    updateControls();
  };
  translation.addEventListener("change", clearPreview);
  file.addEventListener("change", clearPreview);
  batch.addEventListener("change", updateControls);
  if (!translation.value) host.innerHTML = listBlock(t("import"), [t("importNeedsTranslation")], "info");
  updateControls();
  loadJobs();
}

function importModes(id) {
  return `<select id="${id}" class="form-select">${["skip", "merge", "replace"]
    .map((mode) => `<option value="${mode}">${esc(t(mode))}</option>`).join("")}</select>`;
}

async function previewDocx() {
  const fileInput = document.getElementById("i-file");
  const translation = document.getElementById("i-tr");
  const button = document.getElementById("i-preview");
  const host = document.getElementById("import-result");
  const file = fileInput.files[0];
  const translationId = translation.value;
  if (!file || !translationId || button.disabled) return;
  host.replaceChildren();
  if (!/\.docx$/i.test(file.name)) {
    host.innerHTML = listBlock(t("errors"), [t("importDocxOnly")], "danger");
    return;
  }
  button.disabled = true;
  button.dataset.busy = "true";
  const body = new FormData();
  body.append("file", file);
  let selectionChanged = false;
  const invalidate = () => { selectionChanged = true; };
  fileInput.addEventListener("change", invalidate);
  translation.addEventListener("change", invalidate);
  try {
    const draft = await api.request(`/api/admin/imports/preview?translationId=${translationId}`, { method: "POST", body });
    if (!host.isConnected || selectionChanged) return;
    const chapters = draft.chapters?.length ? draft.chapters : [draft];
    if (chapters.length > 1) drawDocument(chapters, translationId, file.name);
    else drawPreview(chapters[0], translationId, file.name);
  } catch (error) {
    if (host.isConnected && !selectionChanged) {
      host.innerHTML = listBlock(t("errors"), [error.status === 413 ? t("importTooLarge") : error.message], "danger");
    }
  } finally {
    fileInput.removeEventListener("change", invalidate);
    translation.removeEventListener("change", invalidate);
    delete button.dataset.busy;
    button.disabled = !translation.value || !fileInput.files.length;
  }
}

function drawDocument(chapters, translationId, fileName) {
  const host = document.getElementById("import-result");
  const blocked = chapters.some((chapter) => chapter.errors?.length || chapter.bookId == null || chapter.chapter == null);
  host.innerHTML = `<div class="card"><div class="card-body">
    <p>${chapters.length} ${esc(t("chapters"))}</p>
    <div class="table-responsive"><table class="table">
      <thead><tr><th>${esc(t("book"))}</th><th>${esc(t("chapter"))}</th><th>${esc(t("verses"))}</th><th>${esc(t("notes"))}</th><th>${esc(t("status"))}</th></tr></thead>
      <tbody>${chapters.map((chapter) => `<tr>
        <td class="script">${esc(chapter.bookNameKo || "—")} ${esc(chapter.bookNameEn ? "· " + chapter.bookNameEn : "")}</td>
        <td>${chapter.chapter ?? "—"}</td>
        <td>${chapter.verseCount} / ${chapter.expectedVerses ?? "—"}</td>
        <td>${chapter.footnoteCount}</td>
        <td>${esc(chapter.errors?.[0] || chapter.warnings?.[0] || t("ready"))}</td>
      </tr>`).join("")}</tbody>
    </table></div>
    <div class="row g-2 align-items-end">
      <div class="col-md-4">${field(t("mode"), importModes("p-mode"))}</div>
      <div class="col-md-4"><button class="btn btn-success" id="p-save" type="button" ${blocked ? "disabled" : ""}>${esc(t("confirmAll"))}</button></div>
    </div>
  </div></div>`;
  const pending = [...chapters];
  document.getElementById("p-save")?.addEventListener("click", () => commitDocument(pending, translationId, fileName));
}

async function commitDocument(chapters, translationId, fileName) {
  const button = document.getElementById("p-save");
  const modeInput = document.getElementById("p-mode");
  if (button.disabled) return;
  button.disabled = modeInput.disabled = true;
  const mode = modeInput.value;
  const failed = [];
  for (const draft of [...chapters]) {
    try {
      await api.post("/api/admin/imports/commit", {
        translationId: Number(translationId),
        bookId: Number(draft.bookId),
        chapter: Number(draft.chapter),
        mode,
        fileName,
        verses: draft.verses
      });
      chapters.splice(chapters.indexOf(draft), 1);
    } catch (error) {
      failed.push(`${draft.bookNameKo || ""} ${draft.chapter}: ${error.data?.errors?.join(" ") || error.message}`);
    }
  }
  modeInput.disabled = button.disabled = chapters.length === 0;
  if (failed.length) toast(failed.join("\n"), false);
  else toast(t("saved"));
  loadJobs();
}

function drawPreview(draft, translationId, fileName) {
  const host = document.getElementById("import-result");
  const choose = draft.needsBookSelection ? `
    <div class="row g-2 mb-3">
      <div class="col-md-6">${field(t("chooseBook"), `<select id="p-book" class="form-select"><option value="">${esc(t("chooseBook"))}</option>${bookOptions(draft.bookId)}</select>`)}</div>
      <div class="col-md-3">${field(t("chapter"), `<input id="p-chapter" class="form-control" type="number" min="1" step="1" required value="${draft.chapter ?? ""}">`)}</div>
    </div>` : `<p>${esc(draft.bookNameKo || "")} ${draft.chapter || ""} · ${draft.verseCount} / ${draft.expectedVerses ?? "—"} · ${t("notes")} ${draft.footnoteCount}</p>`;
  host.innerHTML = `<div class="card"><div class="card-body">
    ${choose}
    ${listBlock(t("errors"), draft.errors, "danger")}
    ${listBlock(t("warnings"), draft.warnings, "warning")}
    <div class="verse-sheet" id="preview-sheet">${draft.verses.map((verse, index) => verseBlock(verse, {
      attr: `data-index="${index}"`,
      originalField: "originalText",
      textField: "text"
    })).join("")}</div>
    <div class="row g-2 align-items-end">
      <div class="col-md-4">${field(t("mode"), importModes("p-mode"))}</div>
      <div class="col-md-4"><button class="btn btn-success" id="p-save" type="button" ${draft.errors?.length ? "disabled" : ""}>${esc(t("confirmImport"))}</button></div>
    </div>
  </div></div>`;
  bindVerseEditors(host, (block) => draft.verses[block.dataset.index]?.footnotes);
  document.getElementById("p-save").addEventListener("click", () => commitPreview(draft, translationId, fileName));
}

function listBlock(title, items, tone) {
  if (!items?.length) return "";
  return `<div class="alert alert-${tone}"><strong>${esc(title)}</strong><ul class="mb-0">${items.map((item) => `<li>${esc(item)}</li>`).join("")}</ul></div>`;
}

async function commitPreview(draft, translationId, fileName) {
  const button = document.getElementById("p-save");
  const mode = document.getElementById("p-mode");
  const book = document.getElementById("p-book");
  const chapterInput = document.getElementById("p-chapter");
  if (button.disabled) return;
  if ((book && !book.value) || (chapterInput && !chapterInput.reportValidity())) {
    toast(t("importChooseDestination"), false);
    return;
  }
  document.querySelectorAll("#preview-sheet .verse-block").forEach((row) => {
    const verse = draft.verses[row.dataset.index];
    const original = row.querySelector('[data-field="originalText"]').value;
    const text = row.querySelector('[data-field="text"]').value;
    verse.redText = (verse.redText || []).filter((span) => span.anchor === "original" ? original === verse.originalText : text === verse.text);
    verse.originalText = original;
    verse.text = text;
  });
  button.disabled = mode.disabled = true;
  let saved = false;
  try {
    const result = await api.post("/api/admin/imports/commit", {
      translationId: Number(translationId),
      bookId: Number(book?.value || draft.bookId),
      chapter: Number(chapterInput?.value || draft.chapter),
      mode: mode.value,
      fileName,
      verses: draft.verses
    });
    saved = true;
    toast(t(result.status === "skipped" ? "importSkipped" : "saved"));
    if (result.warnings?.length) toast(result.warnings.join("\n"), false);
    loadJobs();
  } catch (error) {
    if (error.data?.errors) toast(error.data.errors.join("\n"), false);
    else fail(error);
  } finally { button.disabled = mode.disabled = saved; }
}

async function queueBatch() {
  const input = document.getElementById("i-batch");
  const translation = document.getElementById("i-tr");
  const button = document.getElementById("i-queue");
  const jobs = document.getElementById("i-jobs");
  const files = [...input.files];
  if (!files.length || !translation.value || button.disabled) return;
  button.disabled = input.disabled = true;
  button.dataset.busy = "true";
  const body = new FormData();
  body.append("translationId", translation.value);
  body.append("mode", document.getElementById("i-mode").value);
  files.forEach((file) => body.append("files", file));
  try {
    const queued = await api.request("/api/admin/imports/batch", { method: "POST", body });
    input.value = "";
    toast(t("importQueued"));
    if (jobs.isConnected) watchBatch(queued.batchKey);
  } catch (error) {
    if (error.status === 413) toast(t("importTooLarge"), false);
    else fail(error);
  } finally {
    delete button.dataset.busy;
    input.disabled = false;
    button.disabled = !translation.value || !input.files.length;
  }
}

function watchBatch(batchKey) {
  clearTimeout(batchPoll);
  const host = document.getElementById("i-jobs");
  const bar = document.getElementById("i-bar");
  const tick = async () => {
    const timer = batchPoll;
    try {
      const data = await api.get("/api/admin/imports?batchKey=" + encodeURIComponent(batchKey));
      if (!host.isConnected || batchPoll !== timer) return;
      bar.style.width = data.progress + "%";
      bar.parentElement.setAttribute("aria-valuenow", data.progress);
      drawJobs(data.jobs);
      batchPoll = data.pending ? setTimeout(tick, 1500) : null;
    } catch (error) {
      if (!host.isConnected || batchPoll !== timer) return;
      batchPoll = null;
      fail(error);
    }
  };
  batchPoll = setTimeout(tick, 0);
}

async function loadJobs() {
  const host = document.getElementById("i-jobs");
  if (!host || batchPoll) return;
  try {
    const data = await api.get("/api/admin/imports");
    if (host.isConnected && !batchPoll) drawJobs(data.jobs);
  } catch (error) {
    if (host.isConnected) fail(error);
  }
}

function jobMessages(json) {
  try {
    const messages = JSON.parse(json || "[]");
    return Array.isArray(messages) ? messages : [];
  } catch { return []; }
}

function drawJobs(jobs) {
  const host = document.getElementById("i-jobs");
  if (!host) return;
  host.innerHTML = `<table class="table table-sm"><thead><tr><th>${esc(t("file"))}</th><th>${esc(t("status"))}</th><th>${esc(t("verses"))}</th><th>${esc(t("notes"))}</th><th>${esc(t("progress"))}</th></tr></thead>
    <tbody>${(jobs || []).map((job) => `<tr><td>${esc(job.fileName)}</td><td>${esc(job.status)}
      ${listBlock(t("errors"), jobMessages(job.errorsJson), "danger")}
      ${listBlock(t("warnings"), jobMessages(job.warningsJson), "warning")}
      </td><td>${job.versesCount}</td><td>${job.footnotesCount}</td><td>${job.progress}%</td></tr>`).join("")}</tbody></table>`;
}

async function renderAudit() {
  const rows = await api.get("/api/admin/audit?take=200");
  setView(t("audit"), `
    <div class="card"><div class="card-body table-responsive"><table class="table js-dt">
      <thead><tr><th>${esc(t("when"))}</th><th>${esc(t("who"))}</th><th>${esc(t("what"))}</th><th></th></tr></thead>
      <tbody>${rows.map((row) => `<tr>
        <td>${esc(new Date(row.createdAt).toLocaleString())}</td>
        <td>${esc(row.username || "")}</td>
        <td>${esc(row.action)} ${esc(row.entityType)} ${esc(row.entityId)}</td>
        <td>${caps.admin() ? `<button class="btn btn-sm btn-outline-danger" data-revert="${row.id}" type="button">${esc(t("revert"))}</button>` : ""}</td>
      </tr>`).join("")}</tbody>
    </table></div></div>`);
  mountTables();
}

async function renderUsers() {
  const users = await api.get("/api/admin/users");
  setView(t("users"), `
    <div class="mb-3"><button class="btn btn-primary" id="new-user" type="button">${esc(t("create"))}</button></div>
    <div class="card"><div class="card-body table-responsive"><table class="table js-dt">
      <thead><tr><th>${esc(t("username"))}</th><th>${esc(t("email"))}</th><th>${esc(t("role"))}</th><th>${esc(t("status"))}</th><th></th></tr></thead>
      <tbody>${users.map((user) => `<tr>
        <td>${esc(user.username)}</td><td>${esc(user.email)}</td><td>${esc(user.role)}</td>
        <td>${user.isActive ? esc(t("active")) : esc(t("inactive"))}${user.lockoutEnd ? " · lock" : ""}</td>
        <td><button class="btn btn-sm btn-outline-primary" data-user="${user.id}" type="button">${esc(t("edit"))}</button></td>
      </tr>`).join("")}</tbody>
    </table></div></div>`);
  mountTables();
  document.getElementById("new-user").addEventListener("click", () => userDialog());
  state.users = users;
}

function userDialog(user) {
  const roles = ["Admin", "Editor", "Reviewer", "Reader"].map((role) =>
    `<option ${user?.role === role ? "selected" : ""}>${role}</option>`).join("");
  openDialog(user ? user.username : t("create"), `
    ${user ? "" : field(t("username"), `<input id="f-user" class="form-control mb-3">`)}
    ${field(t("email"), `<input id="f-email" class="form-control mb-3" value="${esc(user?.email || "")}">`)}
    ${field(t("password"), `<input id="f-pass" class="form-control mb-3" type="password" placeholder="${user ? "" : ""}">`)}
    ${field(t("role"), `<select id="f-role" class="form-select mb-3">${roles}</select>`)}
    <div class="form-check"><input id="f-active" class="form-check-input" type="checkbox" ${user?.isActive !== false ? "checked" : ""}><label class="form-check-label" for="f-active">${esc(t("unlock"))}</label></div>`,
    [
      { label: t("cancel"), className: "btn-secondary", dismiss: true },
      { label: t("save"), onClick: () => saveUser(user?.id) }
    ]);
}

async function saveUser(id) {
  const body = {
    username: document.getElementById("f-user")?.value || "",
    email: document.getElementById("f-email").value,
    password: document.getElementById("f-pass").value,
    role: document.getElementById("f-role").value,
    isActive: document.getElementById("f-active").checked
  };
  try {
    if (id) await api.put(`/api/admin/users/${id}`, body);
    else await api.post("/api/admin/users", body);
    closeDialog();
    toast(t("saved"));
    renderUsers();
  } catch (error) { fail(error); }
}

async function renderSettings() {
  const values = await api.get("/api/admin/settings");
  const disabled = caps.admin() ? "" : "readonly";
  const configured = values.fcmConfigured === "true";
  const fcmStatus = values.fcmError
    ? `<p class="text-danger small">${esc(values.fcmError)}</p>`
    : configured
      ? `<p class="small"><i class="bi bi-check-circle text-success"></i> ${esc(t("fcmCurrent"))} <strong>${esc(values.fcmProjectId || "")}</strong> <span class="text-secondary">(${esc(values.fcmClientEmail || "")})</span></p>`
      : `<p class="small text-secondary">${esc(t("fcmNone"))}</p>`;
  const fcmBlock = caps.admin()
    ? `<hr><h3 class="h6">${esc(t("fcm"))}</h3>
       ${fcmStatus}
       <p class="small text-secondary mb-2">${esc(t("fcmHelp"))}${configured ? " " + esc(t("fcmKeep")) : ""}</p>
       <textarea class="form-control font-monospace small mb-2" id="fcm-json" rows="5" spellcheck="false" autocomplete="off" placeholder='{ "type": "service_account", ... }'></textarea>
       <div class="d-flex flex-wrap gap-2 mb-3">
         <label class="btn btn-outline-secondary btn-sm mb-0"><i class="bi bi-filetype-json"></i> ${esc(t("fcmLoad"))}<input type="file" id="fcm-file" accept=".json,application/json" class="d-none"></label>
         ${configured ? `<button class="btn btn-outline-danger btn-sm" id="fcm-remove" type="button"><i class="bi bi-trash"></i> ${esc(t("fcmRemove"))}</button>` : ""}
       </div>`
    : `<p class="text-secondary">FCM: ${configured ? t("active") : t("inactive")}</p>`;
  setView(t("settings"), `
    <div class="card"><div class="card-body">
      ${settingField("min_app_version", t("minVersion"), values, disabled)}
      ${settingField("force_update_message", t("forceMessage"), values, disabled, true)}
      ${settingField("api_base_url", t("apiUrl"), values, disabled)}
      ${settingField("terms_url", t("terms"), values, disabled)}
      <p class="small"><a href="/terms.html" target="_blank" rel="noopener">Términos del servicio / Terms of service</a> · <code>https://biblek.siteapps.net/terms.html</code></p>
      ${settingField("privacy_url", t("privacy"), values, disabled)}
      ${settingField("privacy_contact_email", document.documentElement.lang === "en" ? "Public privacy contact email" : "Correo público de privacidad", values, disabled)}
      <p class="small"><a href="/privacy" target="_blank" rel="noopener">${document.documentElement.lang === "en" ? "View public privacy policy" : "Ver política de privacidad pública"}</a> · <code>https://biblek.siteapps.net/privacy</code></p>
      ${values.privacy_contact_email ? "" : '<p class="small text-warning">Completá el correo público de privacidad antes de enviar la app a Google Play.</p>'}

      ${fcmBlock}
      ${caps.admin() ? `<button class="btn btn-primary" id="save-settings" type="button">${esc(t("save"))}</button>` : ""}
    </div></div>`);
  document.getElementById("save-settings")?.addEventListener("click", saveSettings);
  document.getElementById("fcm-file")?.addEventListener("change", async (event) => {
    const file = event.target.files[0];
    if (file) document.getElementById("fcm-json").value = await file.text();
    event.target.value = "";
  });
  document.getElementById("fcm-remove")?.addEventListener("click", async () => {
    if (!confirm(t("fcmRemoveConfirm"))) return;
    try {
      await api.put("/api/admin/settings", { fcm_service_account: "" });
      toast(t("saved"));
      renderSettings();
    } catch (error) { fail(error); }
  });
}

function settingField(key, label, values, disabled, area) {
  const value = esc(values[key] || "");
  const control = area
    ? `<textarea class="form-control mb-3" data-setting="${key}" rows="3" ${disabled}>${value}</textarea>`
    : `<input class="form-control mb-3" data-setting="${key}" value="${value}" ${disabled}>`;
  return field(label, control);
}

async function saveSettings() {
  const values = {};
  document.querySelectorAll("[data-setting]").forEach((node) => { values[node.dataset.setting] = node.value; });
  const fcm = document.getElementById("fcm-json");
  if (fcm && fcm.value.trim()) values.fcm_service_account = fcm.value.trim();
  try {
    await api.put("/api/admin/settings", values);
    toast(t("saved"));
    renderSettings();
  } catch (error) { fail(error); }
}

async function renderNotifications() {
  const notes = await api.get("/api/admin/notifications");
  setView(t("notifications"), `
    <div class="card"><div class="card-body">
      ${field(t("title"), `<input id="n-title" class="form-control mb-3">`)}
      ${field(t("message"), `<textarea id="n-body" class="form-control mb-3" rows="3"></textarea>`)}
      <button class="btn btn-primary" id="n-send" type="button">${esc(t("send"))}</button>
    </div></div>
    <div class="card"><div class="card-body table-responsive"><table class="table js-dt">
      <thead><tr><th>${esc(t("when"))}</th><th>${esc(t("title"))}</th><th>${esc(t("status"))}</th><th>${esc(t("devices"))}</th><th>${esc(t("delivered"))}</th><th>${esc(t("failedCount"))}</th><th>${esc(t("detail"))}</th></tr></thead>
      <tbody>${notes.map((note) => `<tr><td>${esc(new Date(note.createdAt).toLocaleString())}</td><td>${esc(note.title)}</td><td>${esc(note.status)}</td><td>${note.targetCount}</td><td>${note.successCount ?? 0}</td><td>${note.failureCount ?? 0}</td><td class="small text-secondary">${esc(note.error || "")}</td></tr>`).join("")}</tbody>
    </table></div></div>`);
  mountTables();
  document.getElementById("n-send").addEventListener("click", async () => {
    try {
      const note = await api.post("/api/admin/notifications", {
        title: document.getElementById("n-title").value,
        body: document.getElementById("n-body").value
      });
      toast(note.status === "sent" ? t("saved") : `${note.status}${note.error ? ": " + note.error : ""}`, note.status === "sent");
      renderNotifications();
    } catch (error) { fail(error); }
  });
}

const routes = {
  dashboard: renderDashboard,
  languages: renderLanguages,
  translations: renderTranslations,
  books: renderBooks,
  verses: renderVerses,
  import: renderImport,
  audit: renderAudit,
  users: renderUsers,
  settings: renderSettings,
  notifications: renderNotifications
};

async function render() {
  if (!readSession()) return;
  const parts = (location.hash.replace(/^#\/?/, "") || "dashboard").split("/");
  const name = parts[0];
  const view = routes[name] || renderDashboard;
  try {
    await view(parts[1]);
  } catch (error) {
    fail(error);
  }
}

function showLogin() {
  document.getElementById("login-screen").classList.remove("d-none");
  document.getElementById("app-shell").classList.add("d-none");
  document.body.classList.remove("layout-fixed", "sidebar-expand-lg");
}

function showApp() {
  document.getElementById("login-screen").classList.add("d-none");
  document.getElementById("app-shell").classList.remove("d-none");
  document.body.classList.add("layout-fixed", "sidebar-expand-lg");
  document.getElementById("current-user").textContent = state.user.username;
  document.querySelectorAll("[data-cap]").forEach((node) => {
    node.classList.toggle("d-none", !caps[node.dataset.cap]());
  });
  if (!routeBound) {
    routeBound = true;
    window.addEventListener("hashchange", render);
  }
  if (!location.hash) location.hash = "#/dashboard";
  else render();
  startIdle();
}

function startIdle() {
  if (!activityBound) {
    activityBound = true;
    const mark = () => {
      lastActivity = Date.now();
      if (Date.now() - lastPing > 60000 && readSession()) {
        lastPing = Date.now();
        api.post("/api/admin/auth/ping").catch(() => {});
      }
    };
    ["click", "keydown", "mousemove"].forEach((event) => document.addEventListener(event, mark));
  }
  if (idleTimer) clearInterval(idleTimer);
  idleTimer = setInterval(() => {
    const limit = (state.user?.idleMinutes || 20) * 60 * 1000;
    if (Date.now() - lastActivity > limit) {
      toast(t("idle"), false);
      logout();
    }
  }, 15000);
}

async function logout() {
  try { await api.post("/api/admin/auth/logout"); } catch { /* already gone */ }
  clearSession();
  if (idleTimer) clearInterval(idleTimer);
  idleTimer = null;
  location.hash = "";
  showLogin();
}

function passwordFields() {
  return `
    ${field(t("currentPassword"), `<input id="f-current" class="form-control mb-3" type="password" autocomplete="current-password">`)}
    ${field(t("nextPassword"), `<input id="f-next" class="form-control mb-3" type="password" autocomplete="new-password">`)}
    ${field(t("repeatPassword"), `<input id="f-repeat" class="form-control" type="password" autocomplete="new-password">`)}`;
}

async function submitPassword() {
  const next = document.getElementById("f-next").value;
  if (next !== document.getElementById("f-repeat").value) throw new Error(t("passwordsDiffer"));
  const auth = await api.post("/api/admin/auth/password", {
    currentPassword: document.getElementById("f-current").value,
    nextPassword: next
  });
  writeSession(auth);
  state.user = auth.user;
}

function passwordDialog() {
  openDialog(t("changePassword"), passwordFields(),
    [
      { label: t("cancel"), className: "btn-secondary", dismiss: true },
      { label: t("save"), onClick: async () => {
        try {
          await submitPassword();
          closeDialog();
          toast(t("saved"));
        } catch (error) { fail(error); }
      } }
    ]);
}

let passwordGate = false;

// Se muestra tras el primer ingreso del administrador inicial (o si el servidor lo exige).
function requirePasswordChange() {
  if (passwordGate) return;
  passwordGate = true;
  openDialog(t("mustChangeTitle"), `<p class="text-secondary">${esc(t("mustChangeLead"))}</p>${passwordFields()}`,
    [
      { label: t("logout"), className: "btn-outline-secondary", onClick: () => { passwordGate = false; closeDialog(); logout(); } },
      { label: t("save"), onClick: async () => {
        try {
          await submitPassword();
          passwordGate = false;
          closeDialog();
          toast(t("saved"));
          showApp();
        } catch (error) { fail(error); }
      } }
    ], { locked: true });
}

function enterPanel() {
  if (state.user?.mustChangePassword) requirePasswordChange();
  else showApp();
}

document.addEventListener("click", (event) => {
  const book = event.target.closest("[data-book]");
  if (book) {
    bookDialog(state.books.find((item) => item.id === Number(book.dataset.book)));
    return;
  }
  const language = event.target.closest("[data-edit]");
  if (language) {
    languageDialog(state.languages.find((item) => item.id === Number(language.dataset.edit)));
    return;
  }
  const user = event.target.closest("[data-user]");
  if (user) {
    userDialog((state.users || []).find((item) => item.id === Number(user.dataset.user)));
    return;
  }
  const revert = event.target.closest("[data-revert]");
  if (revert) {
    api.post(`/api/admin/audit/${revert.dataset.revert}/revert`)
      .then(() => { toast(t("reverted")); renderAudit(); })
      .catch(fail);
  }
});

document.getElementById("login-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const error = document.getElementById("login-error");
  error.textContent = "";
  try {
    const auth = await api.request("/api/admin/auth/login", {
      method: "POST",
      anonymous: true,
      json: {
        username: document.getElementById("login-user").value,
        password: document.getElementById("login-password").value
      }
    });
    writeSession(auth);
    state.user = auth.user;
    document.getElementById("login-password").value = "";
    enterPanel();
  } catch (err) {
    error.textContent = err.message;
  }
});

document.getElementById("logout").addEventListener("click", logout);
document.getElementById("change-password").addEventListener("click", passwordDialog);
document.getElementById("lang-switch").addEventListener("change", (event) => {
  panelLang = event.target.value;
  localStorage.setItem("bible-lang", panelLang);
  applyI18n();
  if (readSession()) render();
});

applyI18n();

(async function boot() {
  // Una pestaña nueva no tiene access token, pero la cookie de renovación puede seguir vigente.
  if (!readSession() && !(await refreshSession())) {
    showLogin();
    return;
  }
  try {
    state.user = await api.get("/api/admin/auth/me");
    enterPanel();
  } catch {
    clearSession();
    showLogin();
  }
})();
