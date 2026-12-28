// Builds the policies shown in the app (KatPoliciesActivity): TMessagesProj/src/main/assets/kat_policies/<lang>.html,
// Kat Messenger's (PRIVACY*.md of this repository) and then @HeyKatAI's (from the bot's Mini App: static/groups.js
// has es and en, static/lang/<lang>.js the others). Run it again when either changes:
//   node Tools/kat-policies.cjs <the bot's static folder>
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const root = path.join(__dirname, '..');
const botStatic = process.argv[2];
if (!botStatic) {
    console.error('usage: node Tools/kat-policies.cjs <the bot\'s static folder>');
    process.exit(1);
}
const LANGS = { es: 'PRIVACY.md', en: 'PRIVACY.en.md', ar: 'PRIVACY.ar.md', pt: 'PRIVACY.pt.md', ru: 'PRIVACY.ru.md', zh: 'PRIVACY.zh.md' };

const esc = (s) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
const links = (s) => esc(s).replace(/https?:\/\/[^\s)<]+/g, (u) => `<a href="${u}">${u}</a>`);

// The few forms PRIVACY*.md uses: # and ## titles, "- " lists (a line indented under an item goes on with it), paragraphs (their lines go on with each other).
function markdown(text, joiner) {
    const lines = text.split(/\r?\n/).filter((l) => !/^\[?Español\]?.*·/.test(l));   // (not the line of the languages)
    let html = '';
    let list = null;
    let para = null;
    const flush = () => {
        if (list) html += `<ul>${list.map((i) => `<li>${links(i)}</li>`).join('')}</ul>\n`;
        if (para) html += `<p>${para.map(links).join(joiner)}</p>\n`;
        list = para = null;
    };
    for (const line of lines) {
        const h = line.match(/^(#{1,2}) (.*)/);
        if (h) {
            flush();
            html += `<h${h[1].length}>${esc(h[2])}</h${h[1].length}>\n`;
        } else if (line.startsWith('- ')) {
            if (para) flush();
            (list ??= []).push(line.slice(2));
        } else if (list && /^\s+\S/.test(line)) {
            list[list.length - 1] += joiner + line.trim();
        } else if (line.trim()) {
            if (list) flush();
            (para ??= []).push(line.trim());
        } else {
            flush();
        }
    }
    flush();
    return html;
}

const bot = { window: { KAT_LANG: {} } };
const groups = fs.readFileSync(path.join(botStatic, 'groups.js'), 'utf8');
vm.runInNewContext(groups.slice(groups.indexOf('window.PRIVACY = {')), bot);
for (const lang of ['ar', 'pt', 'ru', 'zh']) {
    vm.runInNewContext(fs.readFileSync(path.join(botStatic, 'lang', lang + '.js'), 'utf8'), bot);
}

const out = path.join(root, 'TMessagesProj/src/main/assets/kat_policies');
fs.mkdirSync(out, { recursive: true });
for (const [lang, file] of Object.entries(LANGS)) {
    const p = bot.window.KAT_LANG[lang]?.privacy ?? bot.window.PRIVACY[lang];
    let html = `<section id="kat">\n${markdown(fs.readFileSync(path.join(root, file), 'utf8'), lang === 'zh' ? '' : ' ')}</section>\n`;
    html += `<section id="bot">\n<h1>${esc(p.title)} · @HeyKatAI</h1>\n<p>${p.intro}</p>\n<p class="updated">${esc(p.updated)}</p>\n`;
    for (const [title, body] of p.sections) html += `<h2>${esc(title)}</h2>\n${body}\n`;
    html += `<p class="updated">${p.footer}</p>\n</section>\n`;
    fs.writeFileSync(path.join(out, lang + '.html'), html);
    console.log(lang, html.length);
}
