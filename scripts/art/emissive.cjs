#!/usr/bin/env node
/**
 * Rebuild after architecture.py and subspace.py. Requires Node 18+ and pngjs@7.
 * node scripts/art/emissive.cjs [--check]
 * Add a full cube with a dedicated signal palette to panels. Never recolour the base sheets.
 */
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { PNG } = require('pngjs');

const assets = path.resolve(__dirname, '../../src/main/resources/assets/drmd');
const models = path.join(assets, 'models/block');
const textures = path.join(assets, 'textures/block');
const check = process.argv.includes('--check');
const outputs = new Map();
const masks = new Set();
let frameCount = 0;
const parse = filename => JSON.parse(fs.readFileSync(filename, 'utf8'));
const readModel = name => parse(path.join(models, name + '.json'));
const writeModel = (name, model) => outputs.set(path.join(models, name + '.json'),
    Buffer.from(JSON.stringify(model, null, 2) + '\n'));

// Only circuit ink and its hot centre. Do not light brushed metal, copper or dim inactive tracks.
const ice = [0x35dafa, 0xceffff, 0xffffff];
const sun = [0xffa62c, 0xfff1a4];
const green = [0x3ced99, 0xebffde];
const red = [0xfa483e, 0xffd593];
const violet = [0xaa8aff, 0xf6ddff];
const panels = {
    locator_panel: green, locator_core: ice, locator_resonator: violet, ship_control_core: ice,
    checkpoint: green, dock: ice, nav_node: sun, enclave_herald: sun, hermetic_gate: sun,
    unstable_reactor: red
};
const consoles = { babel_terminal: ice, babel_lift: sun, babel_relay: red, babel_relay_powered: green };
const grids = ['frame', 'cyan', 'violet', 'gold', 'light', 'energy', 'vault', 'cache'];

function mask(texture, palette, rail = false) {
    if (!texture.startsWith('drmd:block/')) throw Error('Unexpected texture ' + texture);
    const name = texture.slice('drmd:block/'.length);
    const ref = 'drmd:block/emissive/' + name;
    if (masks.has(name)) return ref;
    const source = path.join(textures, name + '.png');
    const output = path.join(textures, 'emissive', name + '.png');
    const {width, height, data} = PNG.sync.read(fs.readFileSync(source));
    if (height % width) throw Error('Expected square frames in ' + name);
    const sheet = new PNG({width, height});
    sheet.data.fill(0);
    const frameSize = width * width;
    for (let frame = 0; frame < height / width; frame++) {
        let count = 0;
        for (let p = frame * frameSize; p < (frame + 1) * frameSize; p++) {
            const i = p * 4;
            const r = data[i], g = data[i+1], b = data[i+2];
            if (data[i+3] !== 255) throw Error('Translucent surface needs a different pass: ' + name);
            // The lattice uses antialiased lines. Select their bright cores, leaving baked halos unlit.
            const signal = palette ? palette.includes((r << 16) | (g << 8) | b) : Math.max(r, g, b) >= 190;
            // The two exposed corner posts sample opposite one-model-unit strips of the rail sprite.
            const x = p % width;
            if (signal && (!rail || x < width/16 || x >= width*15/16)) {
                data.copy(sheet.data, i, i, i+4);
                count++;
            }
        }
        if (!count || count > frameSize / 2) throw Error('Check signal palette of ' + name + ' frame ' + frame);
        frameCount++;
    }
    outputs.set(output, PNG.sync.write(sheet));
    if (height > width) outputs.set(output + '.mcmeta', fs.readFileSync(source + '.mcmeta'));
    masks.add(name);
    return ref;
}

const axes = [['west', 'east'], ['down', 'up'], ['north', 'south']];
const directions = axes.flat();
const light = { block_light: 15, sky_light: 15, ambient_occlusion: false };
const gap = 1/16; // model units = 1/256 block

function overlay(base, target) {
    // Offset each pair *only* along the normal. Expanding the entire box causes
    // coplanar overlap on tiled walls and stretches the mask across adjacent pixels.
    return axes.flatMap((pair, axis) => {
        const faces = {};
        const from = base.from.slice(), to = base.to.slice();
        for (const direction of pair) {
            const face = base.faces[direction];
            if (!face || face.texture !== '#' + target) continue;
            if (direction === pair[0]) from[axis] -= gap;
            else to[axis] += gap;
            faces[direction] = {
                ...face, texture: '#' + target + '_glow',
                uv: face.uv || [0, 0, 16, 16], forge_data: light
            };
        }
        return Object.keys(faces).length ? [{from, to, shade: false, faces}] : [];
    });
}

function template(name, model, targets) {
    const overlays = model.elements.flatMap(e => targets.flatMap(t => overlay(e, t)));
    if (overlays.reduce((n,e) => n + Object.keys(e.faces).length, 0) !== 6)
        throw Error('Unexpected base geometry for ' + name);
    if (name === 'emissive_babel') {
        // Batch both corner strips per visible side. The two inner surfaces of
        // each post remain dark, and no emissive rail spills onto the recessed screen.
        const sides = ['west', 'east', 'north', 'south'];
        const post = direction => [direction, {texture: '#rail', cullface: direction}];
        overlays.push(...overlay({
            from: [0,0,0], to: [16,16,16], faces: Object.fromEntries(sides.map(post))
        }, 'rail'));
    }
    // Cutout rejects the empty part of the mask before it writes colour or depth.
    writeModel(name, {...model, render_type: 'minecraft:cutout', elements: [...model.elements, ...overlays]});
}

function attach(name, family, original, targets, palette) {
    const model = readModel(name);
    const parent = 'drmd:block/emissive_' + family;
    if (![original, parent].includes(model.parent) || model.elements || model.render_type)
        throw Error('Review changed geometry or render layer for ' + name);
    model.parent = parent;
    for (const target of targets) model.textures[target + '_glow'] = mask(model.textures[target], palette);
    if (family === 'babel') model.textures.rail_glow = mask(model.textures.rail, palette, true);
    writeModel(name, model);
}

template('emissive_panel', {
    parent: 'minecraft:block/block',
    textures: {particle: '#all'},
    elements: [{from: [0,0,0], to: [16,16,16],
        faces: Object.fromEntries(directions.map(d => [d, {texture: '#all', cullface: d}]))}]
}, ['all']);
template('emissive_babel', readModel('babel_chassis'), ['screen', 'top']);
template('emissive_grid', readModel('subspace_grid'), ['all']);

for (const [name, palette] of Object.entries(panels))
    attach(name, 'panel', 'minecraft:block/cube_all', ['all'], palette);
for (const [name, palette] of Object.entries(consoles))
    attach(name, 'babel', 'drmd:block/babel_chassis', ['screen', 'top'], palette);
for (const kind of grids)
    attach('subspace_' + kind, 'grid', 'drmd:block/subspace_grid', ['all'], null);

let bytes = 0;
for (const [file, buffer] of outputs) {
    bytes += buffer.length;
    if (check) {
        if (!fs.existsSync(file) || !fs.readFileSync(file).equals(buffer))
            throw Error('Stale generated resource: ' + file);
    } else {
        fs.mkdirSync(path.dirname(file), {recursive: true});
        fs.writeFileSync(file, buffer);
    }
}
console.log({ masks: masks.size, frames: frameCount, resources: outputs.size, bytes });
