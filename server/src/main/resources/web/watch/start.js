// From "Play" to a stream: the best one by itself, the quality dial, or the whole list.
import { library } from './store.js';
import * as addons from './addons.js';
import * as filters from './filters.js';
import { choices, clock, dialog, el, message, pill, toast } from './ui.js';
import { play } from './player.js';

/** What Play starts: the episode in progress, else the first one after the last watched. */
export function nextUp(d) {
  if (d.movie) return d.movie;
  const list = [...d.seasons.filter((s) => s.number > 0), ...d.seasons.filter((s) => s.number === 0)].flatMap((s) => s.episodes);
  const going = library.value('progress', d.item.id);
  const at = going && list.find((e) => e.videoId === going.videoId);
  if (at) return at;
  const last = list.findLastIndex((e) => e.season > 0 && library.isWatched(d.item.id, e.videoId));
  return list[last + 1] ?? list[0];
}
export const playLabel = (d, ep) => { const verb = library.resumeAt(d.item.id, ep.videoId) > 30 ? 'Resume' : 'Play'; return d.movie ? verb : `${verb} ${addons.episodeLabel(d, ep)}`; };

/** Plays a title from a card: what comes next in it, or null when it has nothing to play. */
export async function playTitle(item, videoId) {
  const d = await addons.details(item).catch((x) => { toast(x.message); });
  const ep = d && ((videoId && (d.movie || d.seasons.flatMap((s) => s.episodes).find((x) => x.videoId === videoId))) || nextUp(d));
  if (ep) playNow(d, ep);
  return ep || null;
}

/** Play: starts the top stream this browser can play, or shows the list when none looks right. */
export async function playNow(d, ep) {
  const best = await dialog(d.movie ? d.item.title : `${addons.episodeLabel(d, ep)} · ${ep.title}`, (close) => {
    addons.streams(d, ep).then(({ options }) => {
      const good = filters.apply(options).filter((o) => !addons.warning(o));
      // One the debrid service still has to fetch only when there's nothing else.
      close(good.find((o) => filters.facts(o).cached !== false) || 'list');
    }, () => close('list'));
    return el('div', {}, el('div', { class: 'spinner' }), el('p', { class: 'center', text: 'Finding a stream…' }));
  });
  if (best === 'list') pickStream(d, ep, true); else if (best) start(d, ep, best);
}

/** The quality dial first; "All files" has the whole list, with the filters. */
export async function pickStream(d, ep, whole = false) {
  const heading = d.movie ? d.item.title : `${addons.episodeLabel(d, ep)} · ${ep.title}`;
  let all = false;
  const choice = await dialog(heading, (close) => {
    const box = el('div', {}, el('div', { class: 'spinner' }), el('p', { class: 'center', text: 'Asking your addons…' }));
    const hard = (o) => !!addons.warning(o);
    const dial = ({ options, failed, limited }) => {
      const steps = filters.dial(filters.allowed(options), hard);
      const last = filters.allowed(options).find((o) => !hard(o) && filters.facts(o).cached !== false);
      let at = Math.max(0, steps.findIndex((s) => s.files.includes(last)));
      const draw = () => {
        const { pick } = steps[at], size = filters.facts(pick).sizeGb, focused = box.contains(document.activeElement);
        box.replaceChildren(
          el('div', { class: 'dial', role: 'radiogroup', 'aria-label': 'Quality' }, steps.map((s, i) => el('button', { role: 'radio', 'aria-checked': String(i === at), tabindex: i === at ? 0 : -1, onclick: () => { at = i; draw(); } }, el('b', { text: s.label }), el('small', { text: s.word })))),
          el('div', { class: 'file' }, el('div', {}, el('b', { text: filters.about(pick) || pick.label }), el('small', { text: size ? (size >= 1 ? `${Math.round(size * 10) / 10} GB` : `${Math.round(size * 1024)} MB`) : pick.addon }),
            hard(pick) && el('small', { class: 'warn', text: addons.warning(pick) }), failed.length > 0 && el('small', { class: 'warn', text: limited ? limited.message : `No answer from ${failed.join(', ')}.` })),
          pill(options.length === 1 ? 'The file' : `All ${options.length} files`, () => list(false))),
          pill('Play', () => close({ option: pick }), { cls: 'filled across', ic: 'play' }));
        if (focused) box.querySelector('[aria-checked=true]').focus();
      };
      box.onkeydown = (e) => { const step = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (step && steps[at + step] && e.target.closest('.dial')) { at += step; draw(); box.querySelector('[aria-checked=true]').focus(); } };
      draw();
      box.querySelector('.filled').focus();
    };
    const list = (again) => addons.streams(d, ep, again).then(({ options, failed, limited }) => {
      const kept = all ? filters.sorted(options) : filters.apply(options), hidden = options.length - kept.length;
      const one = (o) => el('button', { class: 'stream', onclick: () => close({ option: o }) }, el('b', { text: o.label }), o.detail && el('small', { text: o.detail }), hard(o) && el('small', { class: 'warn', text: addons.warning(o) }));
      const good = kept.filter((o) => !hard(o)), rest = kept.filter(hard);
      box.replaceChildren(...[
        failed.length && el('p', { class: 'warn', text: limited ? limited.message : `No answer from ${failed.join(', ')}.` }),
        !options.length && message('No streams', 'None of your addons have a direct link for this.'),
        hidden > 0 && el('div', { class: 'hid' }, el('span', { text: `${hidden} hidden by your filters` }), pill('Show all', () => { all = true; list(false); })),
        ...good.map(one), rest.length && el('h3', { text: 'May not play in this browser' }), ...rest.map(one),
        options.length && el('div', { class: 'buttons' }, pill('Filters', () => close('filters'), { ic: 'tune' }), pill('Search again', () => { box.replaceChildren(el('div', { class: 'spinner' })); list(true); }))].filter(Boolean));
    }, trouble);
    const trouble = (e) => box.replaceChildren(message("Couldn't get streams", e.message));
    if (whole) list(false); else addons.streams(d, ep).then((got) => (got.options.length ? dial(got) : list(false)), trouble);
    return box;
  }, 'Which quality?');
  if (choice === 'filters') { await dialog('Stream filters', filters.editor); return pickStream(d, ep, true); }
  if (choice) start(d, ep, choice.option);
}

async function start(d, ep, option) {
  const at = library.resumeAt(d.item.id, ep.videoId);
  let from = 0;
  if (at > 30) {
    if (library.setting('ask_resume', true) === false) from = at;
    else {
      const pick = await dialog('Carry on?', (close) => choices([[`Resume from ${clock(at)}`, 'resume'], ['Start over', 'over']], close));
      if (!pick) return;
      from = pick === 'resume' ? at : 0;
    }
  }
  play({ details: d, episode: ep, option, start: from });
}
