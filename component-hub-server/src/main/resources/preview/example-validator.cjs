const fs = require('fs');
const path = require('path');
const { createRequire } = require('module');

function loadCompilerSfc(toolDirectory) {
    const candidates = [];
    if (toolDirectory) {
        candidates.push(path.join(path.resolve(toolDirectory), 'package.json'));
    }
    candidates.push(path.join(process.cwd(), 'package.json'));
    candidates.push(path.join(process.cwd(), 'config', 'preview-style-tools', 'package.json'));
    candidates.push(path.join(process.cwd(), 'component-hub-web', 'package.json'));
    for (const candidate of candidates) {
        if (!fs.existsSync(candidate)) continue;
        try {
            const req = createRequire(candidate);
            const compiler = req('@vue/compiler-sfc');
            if (compiler && typeof compiler.parse === 'function' && typeof compiler.compileTemplate === 'function') {
                return compiler;
            }
        } catch (_) {
            // Try next candidate.
        }
    }
    throw new Error('Cannot resolve @vue/compiler-sfc');
}

function validateVueExample(compiler, index, sourceCode) {
    const wrapped = /<template[\s>]/i.test(sourceCode)
        ? sourceCode
        : `<template>\n${sourceCode}\n</template>`;
    const parsed = compiler.parse(wrapped, { filename: `Example${index}.vue` });
    if (parsed.errors && parsed.errors.length > 0) {
        return parsed.errors.map(err => err.message || String(err));
    }
    const descriptor = parsed.descriptor;
    if (descriptor.template) {
        const compiled = compiler.compileTemplate({
            source: descriptor.template.content,
            filename: `Example${index}.vue`,
            id: `example-${index}`
        });
        if (compiled.errors && compiled.errors.length > 0) {
            return compiled.errors.map(err => (typeof err === 'string' ? err : err.message || String(err)));
        }
    }
    for (const block of [descriptor.script, descriptor.scriptSetup]) {
        if (!block || !block.content || !block.content.trim()) continue;
        try {
            compiler.babelParse(block.content, {
                sourceType: 'module',
                plugins: block.lang === 'ts' ? ['typescript'] : ['typescript', 'jsx']
            });
        } catch (err) {
            return [err.message || String(err)];
        }
    }
    return [];
}

function validateReactExample(compiler, sourceCode) {
    try {
        compiler.babelParse(sourceCode, {
            sourceType: 'module',
            plugins: ['typescript', 'jsx']
        });
        return [];
    } catch (err) {
        return [err.message || String(err)];
    }
}

function main() {
    const raw = fs.readFileSync(0, 'utf8');
    const input = JSON.parse(raw || '{}');
    const compiler = loadCompilerSfc(input.toolDirectory || '');
    const examples = Array.isArray(input.examples) ? input.examples : [];
    const results = examples.map((example, index) => {
        const framework = String(example.framework || 'VUE3').toUpperCase();
        const code = String(example.sourceCode || '');
        const errors = !code.trim()
            ? ['示例代码为空']
            : (framework.startsWith('REACT')
                ? validateReactExample(compiler, code)
                : validateVueExample(compiler, index, code));
        return {
            index,
            title: String(example.title || ''),
            valid: errors.length === 0,
            errors
        };
    });
    process.stdout.write(JSON.stringify({ results }));
}

try {
    main();
} catch (error) {
    process.stderr.write(error && error.stack ? error.stack : String(error));
    process.exitCode = 1;
}
