'use strict';
// Parse and compile only. Never evaluate model output or repository build configuration.
const fs = require('node:fs');
const path = require('node:path');
const { createRequire } = require('node:module');
try {
  const input = JSON.parse(fs.readFileSync(0, 'utf8'));
  const base = input.toolDirectory || input.packageDirectory;
  const compiler = createRequire(path.join(base, 'package.json'))('@vue/compiler-sfc');
  if (!String(compiler.version || '').startsWith('3.')) throw new Error('校验工具需要受控 @vue/compiler-sfc 3.x');
  const { descriptor: sfc, errors } = compiler.parse(input.source, { filename: 'PreviewDemo.vue' });
  if (errors.length) throw new Error(errors.map(e => e.message || e).join('; '));
  if (!sfc.template || !sfc.script || sfc.scriptSetup || sfc.customBlocks.length) throw new Error('需要普通 template + script，不允许 setup 或自定义块');
  for (const block of [sfc.template, sfc.script, ...sfc.styles]) {
    if (block.src || block.lang || block.attrs.module) throw new Error('演示文件不允许外部块、lang 或 CSS module');
  }
  if (sfc.styles.some(s => /@import|url\s*\(|expression\s*\(/i.test(s.content))) throw new Error('演示 CSS 不允许外部资源');
  const script = compiler.compileScript(sfc, { id: 'preview-demo' });
  for (const prop of ['previewProps', 'previewListeners', 'previewSlots']) {
    if (script.bindings[prop] !== 'props') throw new Error('缺少演示协议 prop: ' + prop);
  }
  let imports = 0;
  let registered = false;
  const forwarding = new Set();
  const walk = node => {
    if (!node || typeof node !== 'object') return;
    if (node.type === 'ImportDeclaration') {
      if (node.source.value !== input.targetImport || node.specifiers.length !== 1
        || node.specifiers[0].type !== 'ImportDefaultSpecifier' || node.specifiers[0].local.name !== 'PreviewTarget') {
        throw new Error('只允许默认导入真实组件 PreviewTarget');
      }
      imports++;
    }
    if (node.type === 'ImportExpression' || node.type === 'Import' || node.type === 'ExportAllDeclaration'
      || (node.type === 'ExportNamedDeclaration' && node.source)) throw new Error('禁止动态导入或重新导出');
    if (node.type === 'ObjectProperty' && (node.key.name || node.key.value) === 'components' && node.value.type === 'ObjectExpression') {
      registered = node.value.properties.some(p => p.type === 'ObjectProperty' && (p.key.name || p.key.value) === 'PreviewTarget' && p.value.name === 'PreviewTarget');
    }
    if (node.type === 'MemberExpression' && node.object.type === 'ThisExpression' && !node.computed
      && ['previewProps', 'previewListeners'].includes(node.property.name)) forwarding.add(node.property.name);
    // This is a bounded structural contract check, not a JavaScript security sandbox.
    if (node.type === 'Identifier' && ['require', 'eval', 'Function', 'fetch', 'XMLHttpRequest', 'WebSocket', 'document', 'window', 'parent', 'top', 'globalThis', 'localStorage', 'sessionStorage', 'navigator', 'location'].includes(node.name)) {
      throw new Error('演示文件包含不支持的全局 API: ' + node.name);
    }
    for (const [key, value] of Object.entries(node)) {
      if (['loc', 'start', 'end', 'extra'].includes(key)) continue;
      if (Array.isArray(value)) value.forEach(walk); else if (value && typeof value === 'object') walk(value);
    }
  };
  script.scriptAst.forEach(walk);
  if (imports !== 1 || !registered) throw new Error('必须导入并注册真实组件 PreviewTarget');
  if (forwarding.size !== 2) throw new Error('演示必须使用宿主参数和事件监听器');
  const compiled = compiler.compileTemplate({ source: sfc.template.content, filename: 'PreviewDemo.vue', id: 'preview-demo' });
  if (compiled.errors.length) throw new Error(compiled.errors.map(e => e.message || e).join('; '));
  const ast = compiler.parse(input.source).descriptor.template.ast;
  if (ast.children.filter(n => n.type === 1 || (n.type === 2 && n.content.trim())).length !== 1) throw new Error('演示模板需要一个根节点');
  let target = false;
  const visitTemplate = node => {
    if (node.type === 1) {
      if (['script', 'iframe', 'object', 'embed', 'link', 'style'].includes(node.tag.toLowerCase())) throw new Error('不支持的演示标签');
      if (node.tag === 'PreviewTarget' || node.tag === 'preview-target') {
        const has = (name, value) => node.props.some(p => p.type === 7 && p.name === name && !p.arg && p.exp && p.exp.content === value);
        if (!has('bind', 'targetProps') || !has('on', 'targetListeners')) throw new Error('真实组件必须透传 targetProps 与 targetListeners');
        target = true;
      }
      if (node.props.some(p => p.type === 7 && p.name === 'html')) throw new Error('不允许 v-html');
    }
    (node.children || []).forEach(visitTemplate);
  };
  visitTemplate(ast);
  if (!target || !sfc.template.content.includes('previewSlots')) throw new Error('模板必须展示真实组件并支持 previewSlots');
  process.stdout.write(JSON.stringify({ valid: true }));
} catch (error) {
  process.stderr.write(String(error.message || error).slice(0, 2000));
  process.exitCode = 1;
}
