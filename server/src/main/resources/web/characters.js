// The little characters for profile pictures, drawn in the profile's own colour. The apps have the same drawings
// (shared/src/main/kotlin/app/materialbox/ui/ProfileCharacters.kt), and a test keeps the two in step.
// Each shape is [colour, path, line width or 0 when filled]: l is white, d a dark shade of the profile's colour, t a light one.
export const CHARACTERS = [
  {"id":"cat","name":"Cat","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["l","M21 58L23 24Q24 19 28 22L45 34H55L72 22Q76 19 77 24L79 58Z",0],["t","M28 40L29 29L38 36Z",0],["t","M72 40L71 29L62 36Z",0],["l","M19 58A31 27 0 1 0 81 58A31 27 0 1 0 19 58Z",0],["d","M32.8 57A4.2 4.8 0 1 0 41.2 57A4.2 4.8 0 1 0 32.8 57Z",0],["d","M58.8 57A4.2 4.8 0 1 0 67.2 57A4.2 4.8 0 1 0 58.8 57Z",0],["t","M24 67A5 3.6 0 1 0 34 67A5 3.6 0 1 0 24 67Z",0],["t","M66 67A5 3.6 0 1 0 76 67A5 3.6 0 1 0 66 67Z",0],["d","M46.5 63.5H53.5L50 67.2Z",0],["d","M43.5 70Q47 73.5 50 69.5Q53 73.5 56.5 70",2.6]]},
  {"id":"dog","name":"Dog","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["l","M20 56A30 29 0 1 0 80 56A30 29 0 1 0 20 56Z",0],["t","M12.8 51.7A9.5 20 14 1 0 31.2 56.3A9.5 20 14 1 0 12.8 51.7Z",0],["t","M68.8 56.3A9.5 20 -14 1 0 87.2 51.7A9.5 20 -14 1 0 68.8 56.3Z",0],["t","M52 51A10 11 0 1 0 72 51A10 11 0 1 0 52 51Z",0],["d","M32.8 53A4.2 4.8 0 1 0 41.2 53A4.2 4.8 0 1 0 32.8 53Z",0],["d","M58.8 53A4.2 4.8 0 1 0 67.2 53A4.2 4.8 0 1 0 58.8 53Z",0],["l","M36 67A14 11 0 1 0 64 67A14 11 0 1 0 36 67Z",0],["d","M44.5 62A5.5 4 0 1 0 55.5 62A5.5 4 0 1 0 44.5 62Z",0],["d","M44 69.5Q47 73.5 50 69.5Q53 73.5 56 69.5",2.6]]},
  {"id":"bear","name":"Bear","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["l","M14 34A12 12 0 1 0 38 34A12 12 0 1 0 14 34Z",0],["l","M62 34A12 12 0 1 0 86 34A12 12 0 1 0 62 34Z",0],["t","M20 34A6 6 0 1 0 32 34A6 6 0 1 0 20 34Z",0],["t","M68 34A6 6 0 1 0 80 34A6 6 0 1 0 68 34Z",0],["l","M18 57A32 28 0 1 0 82 57A32 28 0 1 0 18 57Z",0],["d","M32.8 54A4.2 4.8 0 1 0 41.2 54A4.2 4.8 0 1 0 32.8 54Z",0],["d","M58.8 54A4.2 4.8 0 1 0 67.2 54A4.2 4.8 0 1 0 58.8 54Z",0],["t","M37 67A13 10 0 1 0 63 67A13 10 0 1 0 37 67Z",0],["d","M45 63A5 3.6 0 1 0 55 63A5 3.6 0 1 0 45 63Z",0],["d","M50 66V70",2.6],["d","M46 70Q50 74.4 54 70",3]]},
  {"id":"bunny","name":"Bunny","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["l","M28.6 27.2A8.5 23 -8 1 0 45.4 24.8A8.5 23 -8 1 0 28.6 27.2Z",0],["l","M54.6 24.8A8.5 23 8 1 0 71.4 27.2A8.5 23 8 1 0 54.6 24.8Z",0],["t","M33.3 28.6A4 15 -8 1 0 41.3 27.4A4 15 -8 1 0 33.3 28.6Z",0],["t","M58.7 27.4A4 15 8 1 0 66.7 28.6A4 15 8 1 0 58.7 27.4Z",0],["l","M21 61A29 25 0 1 0 79 61A29 25 0 1 0 21 61Z",0],["d","M32.8 59A4.2 4.8 0 1 0 41.2 59A4.2 4.8 0 1 0 32.8 59Z",0],["d","M58.8 59A4.2 4.8 0 1 0 67.2 59A4.2 4.8 0 1 0 58.8 59Z",0],["t","M26 68A5 3.6 0 1 0 36 68A5 3.6 0 1 0 26 68Z",0],["t","M64 68A5 3.6 0 1 0 74 68A5 3.6 0 1 0 64 68Z",0],["d","M47 65H53L50 68.2Z",0],["d","M45 71.5Q48 74 50 71Q52 74 55 71.5",2.4]]},
  {"id":"fox","name":"Fox","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["l","M18 54L20 21Q21 16 25 19L46 33H54L75 19Q79 16 80 21L82 54Z",0],["d","M24.5 36L25.5 26L35 33Z",0],["d","M75.5 36L74.5 26L65 33Z",0],["t","M18 52C18 38 32 30 50 30C68 30 82 38 82 52C82 68 62 84 50 84C38 84 18 68 18 52Z",0],["l","M18 52C30 50 42 58 50 72C58 58 70 50 82 52C82 68 62 84 50 84C38 84 18 68 18 52Z",0],["d","M29.8 56A4.2 4.8 0 1 0 38.2 56A4.2 4.8 0 1 0 29.8 56Z",0],["d","M61.8 56A4.2 4.8 0 1 0 70.2 56A4.2 4.8 0 1 0 61.8 56Z",0],["d","M44.8 76A5.2 4.2 0 1 0 55.2 76A5.2 4.2 0 1 0 44.8 76Z",0]]},
  {"id":"panda","name":"Panda","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["d","M13 33A12 12 0 1 0 37 33A12 12 0 1 0 13 33Z",0],["d","M63 33A12 12 0 1 0 87 33A12 12 0 1 0 63 33Z",0],["l","M18 57A32 28 0 1 0 82 57A32 28 0 1 0 18 57Z",0],["d","M28.1 50.8A9 10.5 28 1 0 43.9 59.2A9 10.5 28 1 0 28.1 50.8Z",0],["d","M56.1 59.2A9 10.5 -28 1 0 71.9 50.8A9 10.5 -28 1 0 56.1 59.2Z",0],["l","M33.9 54.5A3.6 3.6 0 1 0 41.1 54.5A3.6 3.6 0 1 0 33.9 54.5Z",0],["l","M58.9 54.5A3.6 3.6 0 1 0 66.1 54.5A3.6 3.6 0 1 0 58.9 54.5Z",0],["d","M45.4 66A4.6 3.4 0 1 0 54.6 66A4.6 3.4 0 1 0 45.4 66Z",0],["d","M45.5 71Q50 76 54.5 71",3]]},
  {"id":"frog","name":"Frog","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["l","M17 37A14 14 0 1 0 45 37A14 14 0 1 0 17 37Z",0],["l","M55 37A14 14 0 1 0 83 37A14 14 0 1 0 55 37Z",0],["l","M16 62A34 23 0 1 0 84 62A34 23 0 1 0 16 62Z",0],["d","M24.4 37A6.6 6.6 0 1 0 37.6 37A6.6 6.6 0 1 0 24.4 37Z",0],["d","M62.4 37A6.6 6.6 0 1 0 75.6 37A6.6 6.6 0 1 0 62.4 37Z",0],["l","M31.2 34.6A2.2 2.2 0 1 0 35.6 34.6A2.2 2.2 0 1 0 31.2 34.6Z",0],["l","M69.2 34.6A2.2 2.2 0 1 0 73.6 34.6A2.2 2.2 0 1 0 69.2 34.6Z",0],["d","M34 64Q50 78 66 64",3.4],["t","M20 62A5 3.6 0 1 0 30 62A5 3.6 0 1 0 20 62Z",0],["t","M70 62A5 3.6 0 1 0 80 62A5 3.6 0 1 0 70 62Z",0]]},
  {"id":"owl","name":"Owl","shapes":[["l","M20 104V46Q18 32 20 20Q32 24 40 28H60Q68 24 80 20Q82 32 80 46V104Z",0],["t","M20.5 49A15.5 15.5 0 1 0 51.5 49A15.5 15.5 0 1 0 20.5 49Z",0],["t","M48.5 49A15.5 15.5 0 1 0 79.5 49A15.5 15.5 0 1 0 48.5 49Z",0],["l","M25.5 49A10.5 10.5 0 1 0 46.5 49A10.5 10.5 0 1 0 25.5 49Z",0],["l","M53.5 49A10.5 10.5 0 1 0 74.5 49A10.5 10.5 0 1 0 53.5 49Z",0],["d","M31 49A6 6 0 1 0 43 49A6 6 0 1 0 31 49Z",0],["d","M57 49A6 6 0 1 0 69 49A6 6 0 1 0 57 49Z",0],["d","M44.5 60H55.5L50 69Z",0],["t","M38 80Q42 85 46 80",3],["t","M54 80Q58 85 62 80",3],["t","M46 90Q50 95 54 90",3]]},
  {"id":"penguin","name":"Penguin","shapes":[["d","M20 104V52C20 32 33 20 50 20C67 20 80 32 80 52V104Z",0],["l","M50 41C44 32 27 37 27 54C27 63 31 68 33 73C31 80 30 92 30 104H70C70 92 69 80 67 73C69 68 73 63 73 54C73 37 56 32 50 41Z",0],["d","M34.8 54A4.2 4.8 0 1 0 43.2 54A4.2 4.8 0 1 0 34.8 54Z",0],["d","M56.8 54A4.2 4.8 0 1 0 65.2 54A4.2 4.8 0 1 0 56.8 54Z",0],["t","M42.5 61Q50 57 57.5 61Q54 69 50 69Q46 69 42.5 61Z",0],["t","M28 65A5 3.6 0 1 0 38 65A5 3.6 0 1 0 28 65Z",0],["t","M62 65A5 3.6 0 1 0 72 65A5 3.6 0 1 0 62 65Z",0]]},
  {"id":"ghost","name":"Ghost","shapes":[["l","M20 86V50C20 31 33 18 50 18C67 18 80 31 80 50V86Q80 91 75.5 88L70 84.5L62.5 90Q60 92 57.5 90L50 84.5L42.5 90Q40 92 37.5 90L30 84.5L24.5 88Q20 91 20 86Z",0],["d","M33 47A5 5.8 0 1 0 43 47A5 5.8 0 1 0 33 47Z",0],["d","M57 47A5 5.8 0 1 0 67 47A5 5.8 0 1 0 57 47Z",0],["d","M45.6 60A4.4 5.4 0 1 0 54.4 60A4.4 5.4 0 1 0 45.6 60Z",0],["t","M25 58A5 3.6 0 1 0 35 58A5 3.6 0 1 0 25 58Z",0],["t","M65 58A5 3.6 0 1 0 75 58A5 3.6 0 1 0 65 58Z",0]]},
  {"id":"robot","name":"Robot","shapes":[["l","M35 82H65A9 9 0 0 1 74 91V97A9 9 0 0 1 65 106H35A9 9 0 0 1 26 97V91A9 9 0 0 1 35 82Z",0],["t","M50 28V18",4],["t","M44.5 15A5.5 5.5 0 1 0 55.5 15A5.5 5.5 0 1 0 44.5 15Z",0],["t","M15 47H17A4 4 0 0 1 21 51V61A4 4 0 0 1 17 65H15A4 4 0 0 1 11 61V51A4 4 0 0 1 15 47Z",0],["t","M83 47H85A4 4 0 0 1 89 51V61A4 4 0 0 1 85 65H83A4 4 0 0 1 79 61V51A4 4 0 0 1 83 47Z",0],["l","M34 28H66A16 16 0 0 1 82 44V62A16 16 0 0 1 66 78H34A16 16 0 0 1 18 62V44A16 16 0 0 1 34 28Z",0],["d","M37 39H63A11 11 0 0 1 74 50V52A11 11 0 0 1 63 63H37A11 11 0 0 1 26 52V50A11 11 0 0 1 37 39Z",0],["l","M34.4 51A4.6 4.6 0 1 0 43.6 51A4.6 4.6 0 1 0 34.4 51Z",0],["l","M56.4 51A4.6 4.6 0 1 0 65.6 51A4.6 4.6 0 1 0 56.4 51Z",0],["d","M42 70.5H58",3.2]]},
  {"id":"alien","name":"Alien","shapes":[["l","M46 80H54A12 12 0 0 1 66 92V94A12 12 0 0 1 54 106H46A12 12 0 0 1 34 94V92A12 12 0 0 1 46 80Z",0],["t","M37 26L31 13",3.6],["t","M63 26L69 13",3.6],["t","M25.5 12A5 5 0 1 0 35.5 12A5 5 0 1 0 25.5 12Z",0],["t","M64.5 12A5 5 0 1 0 74.5 12A5 5 0 1 0 64.5 12Z",0],["l","M50 22C70 22 82 35 82 50C82 68 64 84 50 84C36 84 18 68 18 50C18 35 30 22 50 22Z",0],["d","M28.4 56.5A7.5 11 -28 1 0 41.6 49.5A7.5 11 -28 1 0 28.4 56.5Z",0],["d","M58.4 49.5A7.5 11 28 1 0 71.6 56.5A7.5 11 28 1 0 58.4 49.5Z",0],["l","M34.6 48.5A2.4 2.4 0 1 0 39.4 48.5A2.4 2.4 0 1 0 34.6 48.5Z",0],["l","M64.6 48.5A2.4 2.4 0 1 0 69.4 48.5A2.4 2.4 0 1 0 64.6 48.5Z",0],["d","M45.5 71Q50 76 54.5 71",3]]},
  {"id":"monster","name":"Monster","shapes":[["t","M28 34Q18 28 20 15Q30 17 38 27Z",0],["t","M72 34Q82 28 80 15Q70 17 62 27Z",0],["l","M18 104V56C18 37 31 24 50 24C69 24 82 37 82 56V104Z",0],["t","M33.5 49A16.5 16.5 0 1 0 66.5 49A16.5 16.5 0 1 0 33.5 49Z",0],["l","M37.5 49A12.5 12.5 0 1 0 62.5 49A12.5 12.5 0 1 0 37.5 49Z",0],["d","M43 49A7 7 0 1 0 57 49A7 7 0 1 0 43 49Z",0],["l","M50.6 46A2.4 2.4 0 1 0 55.4 46A2.4 2.4 0 1 0 50.6 46Z",0],["d","M34 72Q50 82 66 72",3.4],["l","M40 76.5L43.5 82L47 78Z",0]]},
  {"id":"ninja","name":"Ninja","shapes":[["l","M14 104C14 88 30 82 50 82C70 82 86 88 86 104Z",0],["t","M74 44Q88 36 94 42Q88 48 78 49Z",0],["t","M76 48Q90 52 92 62Q82 60 74 53Z",0],["d","M18 55A32 30 0 1 0 82 55A32 30 0 1 0 18 55Z",0],["l","M21 49Q50 42 79 49Q82 56 79 63Q50 69 21 63Q18 56 21 49Z",0],["t","M21.5 42Q50 33 78.5 42L80 49Q50 41 20 49Z",0],["d","M32.6 56A4.4 5.1 0 1 0 41.4 56A4.4 5.1 0 1 0 32.6 56Z",0],["d","M58.6 56A4.4 5.1 0 1 0 67.4 56A4.4 5.1 0 1 0 58.6 56Z",0],["d","M31 50L41 52.5",2.8],["d","M69 50L59 52.5",2.8]]}
];

// Faces from anime and shows, the same as the apps' (common/ui/ProfilePortraits.kt). The face is a circle around x, y, in
// parts of the picture's width and height, with a radius of r in parts of its width.
export const PORTRAITS = [
  {"id": "roxy", "name": "Roxy", "from": "Mushoku Tensei", "url": "https://s4.anilist.co/file/anilistcdn/character/large/b88350-QU1iwgZ887U8.png", "aspect": 0.6667, "x": 0.5, "y": 0.4, "r": 0.5, "color": "#4468e8", "anime": true},
  {"id": "rem", "name": "Rem", "from": "Re:Zero", "url": "https://s4.anilist.co/file/anilistcdn/character/large/b88575-Ayu8UPDA8NS6.png", "aspect": 0.6667, "x": 0.5, "y": 0.355, "r": 0.5, "color": "#3fa4ea", "anime": true},
  {"id": "eren", "name": "Eren", "from": "Attack on Titan", "url": "https://s4.anilist.co/file/anilistcdn/character/large/b40882-dsj7IP943WFF.jpg", "aspect": 0.6667, "x": 0.5, "y": 0.44, "r": 0.5, "color": "#2e9a63", "anime": true},
  {"id": "frieren", "name": "Frieren", "from": "Frieren", "url": "https://s4.anilist.co/file/anilistcdn/character/large/b176754-PCnpqIOkjhFk.png", "aspect": 0.6667, "x": 0.5, "y": 0.36, "r": 0.5, "color": "#e0a63c", "anime": true},
  {"id": "maomao", "name": "Maomao", "from": "The Apothecary Diaries", "url": "https://s4.anilist.co/file/anilistcdn/character/large/b126824-MqsCncTO1qpv.png", "aspect": 0.6667, "x": 0.5, "y": 0.36, "r": 0.5, "color": "#17a79a", "anime": true},
  {"id": "ai", "name": "Ai", "from": "Oshi no Ko", "url": "https://s4.anilist.co/file/anilistcdn/character/large/b172759-cccVhJ2fQA92.png", "aspect": 0.6667, "x": 0.5, "y": 0.42, "r": 0.5, "color": "#d93ba6", "anime": true},
  {"id": "walter", "name": "Walter White", "from": "Breaking Bad", "url": "https://static.tvmaze.com/uploads/images/original_untouched/0/2404.jpg", "aspect": 0.6667, "x": 0.5, "y": 0.415, "r": 0.4, "color": "#6c9e2f", "anime": false},
  {"id": "steve", "name": "Steve", "from": "Stranger Things", "url": "https://static.tvmaze.com/uploads/images/original_untouched/602/1506068.jpg", "aspect": 0.7141, "x": 0.47, "y": 0.36, "r": 0.42, "color": "#db3a2c", "anime": false},
  {"id": "joel", "name": "Joel", "from": "The Last of Us", "url": "https://images.metahub.space/background/medium/tt3581920/img", "aspect": 1.7778, "x": 0.19, "y": 0.28, "r": 0.125, "color": "#b0752f", "anime": false},
  {"id": "mark", "name": "Mark", "from": "Severance", "url": "https://static.tvmaze.com/uploads/images/original_untouched/407/1018894.jpg", "aspect": 0.8529, "x": 0.5, "y": 0.43, "r": 0.42, "color": "#2f8fa8", "anime": false},
  {"id": "daenerys", "name": "Daenerys", "from": "Game of Thrones", "url": "https://static.tvmaze.com/uploads/images/original_untouched/567/1418483.jpg", "aspect": 0.7143, "x": 0.54, "y": 0.34, "r": 0.4, "color": "#8c78d0", "anime": false},
  {"id": "wednesday", "name": "Wednesday", "from": "Wednesday", "url": "https://static.tvmaze.com/uploads/images/original_untouched/432/1082139.jpg", "aspect": 0.6665, "x": 0.5, "y": 0.225, "r": 0.235, "color": "#6a3cc8", "anime": false}
];

/** The colour that stands for a profile. */
export const light = (p) => PORTRAITS.find((x) => x.id === p.avatar)?.color ?? '#' + (Number(p.color) % 0x1000000).toString(16).padStart(6, '0');

function portrait(p) {
  const box = document.createElement('span');
  box.className = 'character portrait';
  box.style.background = p.color;
  const img = document.createElement('img');
  const wide = 50 / p.r;
  Object.assign(img.style, { width: `${wide}%`, height: `${wide / p.aspect}%`, left: `${50 - p.x * wide}%`, top: `${50 - (p.y * wide) / p.aspect}%` });
  img.alt = '';
  img.referrerPolicy = 'no-referrer';
  img.onerror = () => img.remove();
  img.src = p.url;
  box.append(img);
  return box;
}

const SVG = 'http://www.w3.org/2000/svg';
const mix = (color, to, part) => '#' + [65536, 256, 1].map((unit) => {
  const c = Math.floor(Number(color) / unit) % 256;
  return Math.round(c + (to - c) * part).toString(16).padStart(2, '0');
}).join('');

/** A portrait, or a character as an SVG. Null for none or one this version doesn't know. */
export function character(id, color) {
  const face = PORTRAITS.find((p) => p.id === id);
  if (face) return portrait(face);
  const found = CHARACTERS.find((c) => c.id === id);
  if (!found) return null;
  const fills = { l: '#ffffff', d: mix(color, 0, 0.72), t: mix(color, 255, 0.55) };
  const svg = document.createElementNS(SVG, 'svg');
  for (const [k, v] of Object.entries({ viewBox: '-6.8 -14.2 113.6 113.6', class: 'character', 'aria-hidden': 'true' })) svg.setAttribute(k, v);
  for (const [tone, d, width] of found.shapes) {
    const path = document.createElementNS(SVG, 'path');
    const look = width ? { fill: 'none', stroke: fills[tone], 'stroke-width': width, 'stroke-linecap': 'round', 'stroke-linejoin': 'round' } : { fill: fills[tone] };
    for (const [k, v] of Object.entries({ d, ...look })) path.setAttribute(k, v);
    svg.append(path);
  }
  return svg;
}
