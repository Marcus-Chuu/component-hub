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
            if (compiler && typeof compiler.parse === 'function' && typeof compiler.babelParse === 'function') {
                return compiler;
            }
        } catch (_) {
            // Try next candidate.
        }
    }
    throw new Error('Cannot resolve @vue/compiler-sfc from toolDirectory or workspace node_modules');
}

function stripOuterQuotes(text) {
    if (!text) return '';
    return String(text).replace(/^['"`]|['"`]$/g, '');
}

function sourceSlice(code, node) {
    if (!code || !node || typeof node.start !== 'number' || typeof node.end !== 'number') return '';
    return code.slice(node.start, node.end).trim();
}

function propertyName(node) {
    if (!node) return '';
    if (node.type === 'Identifier') return node.name;
    if (node.type === 'StringLiteral' || node.type === 'Literal') return String(node.value);
    if (node.type === 'NumericLiteral') return String(node.value);
    return '';
}

function formatTsType(code, typeNode) {
    if (!typeNode) return 'unknown';
    const raw = sourceSlice(code, typeNode);
    return raw || 'unknown';
}

function extractTsUnionOptions(code, typeNode) {
    if (!typeNode) return '';
    if (typeNode.type === 'TSUnionType' && Array.isArray(typeNode.types)) {
        const literals = typeNode.types
            .filter(t => t.type === 'TSLiteralType' && t.literal)
            .map(t => stripOuterQuotes(sourceSlice(code, t.literal)))
            .filter(Boolean);
        return literals.join(' / ');
    }
    return '';
}

function collectTypeDeclarations(ast, code, map) {
    const body = (ast && ast.program && Array.isArray(ast.program.body)) ? ast.program.body : [];
    for (const stmt of body) {
        const decl = (stmt.type === 'ExportNamedDeclaration' && stmt.declaration) ? stmt.declaration : stmt;
        if (decl && (decl.type === 'TSInterfaceDeclaration' || decl.type === 'TSTypeAliasDeclaration') && decl.id) {
            map.set(decl.id.name, { node: decl, code });
        }
    }
}

function parseBabel(compiler, source, filename) {
    const isTs = /\.tsx?$/i.test(filename) || /\blang\s*=\s*['"]ts['"]/i.test(source);
    const isJsx = /\.[jt]sx$/i.test(filename) || /\blang\s*=\s*['"][jt]sx['"]/i.test(source);
    const plugins = [];
    if (isTs || filename.endsWith('.vue')) plugins.push('typescript');
    if (isJsx || filename.endsWith('.tsx') || filename.endsWith('.jsx')) plugins.push('jsx');
    try {
        return compiler.babelParse(source, { sourceType: 'module', plugins });
    } catch (_) {
        // Retry with safe superset plugins if language attribute omitted
        return compiler.babelParse(source, {
            sourceType: 'module',
            plugins: ['typescript', 'jsx'],
            errorRecovery: true
        });
    }
}

function walkAst(node, visitor) {
    if (!node || typeof node !== 'object') return;
    if (Array.isArray(node)) {
        for (const item of node) walkAst(item, visitor);
        return;
    }
    if (typeof node.type === 'string') {
        visitor(node);
    }
    for (const key of Object.keys(node)) {
        if (key === 'loc' || key === 'start' || key === 'end' || key === 'extra') continue;
        const val = node[key];
        if (val && typeof val === 'object') {
            walkAst(val, visitor);
        }
    }
}

function isExternalPackage(specifier) {
    if (!specifier || specifier.startsWith('.') || specifier.startsWith('/') || specifier.startsWith('@/')
        || specifier.startsWith('~/') || specifier.startsWith('#')) {
        return false;
    }
    return true;
}

function normalizePackageName(specifier) {
    if (!specifier) return '';
    if (specifier.startsWith('@')) {
        const parts = specifier.split('/');
        return parts.length >= 2 ? parts[0] + '/' + parts[1] : specifier;
    }
    return specifier.split('/')[0];
}

function addProp(propsMap, prop) {
    if (!prop || !prop.name) return;
    const existing = propsMap.get(prop.name);
    if (!existing) {
        propsMap.set(prop.name, prop);
        return;
    }
    propsMap.set(prop.name, {
        name: prop.name,
        dataType: existing.dataType && existing.dataType !== 'unknown' ? existing.dataType : (prop.dataType || 'unknown'),
        required: existing.required || prop.required,
        defaultValue: existing.defaultValue !== '' ? existing.defaultValue : (prop.defaultValue || ''),
        optionalValues: existing.optionalValues || prop.optionalValues || ''
    });
}

function addEvent(eventsMap, evt) {
    if (!evt || !evt.name) return;
    const existing = eventsMap.get(evt.name);
    if (!existing) {
        eventsMap.set(evt.name, evt);
        return;
    }
    eventsMap.set(evt.name, {
        name: evt.name,
        callbackParams: existing.callbackParams || evt.callbackParams || '',
        returnType: existing.returnType || evt.returnType || ''
    });
}

function addSlot(slotsMap, slot) {
    if (!slot || !slot.name) return;
    const existing = slotsMap.get(slot.name);
    if (!existing) {
        slotsMap.set(slot.name, slot);
        return;
    }
    slotsMap.set(slot.name, {
        name: slot.name,
        slotProps: existing.slotProps || slot.slotProps || ''
    });
}

function extractPropsFromTsType(typeNode, typeCode, typeDecls, propsMap, defaultsMap) {
    if (!typeNode) return;
    if (typeNode.type === 'TSTypeLiteral' && Array.isArray(typeNode.members)) {
        for (const member of typeNode.members) {
            if (member.type !== 'TSPropertySignature') continue;
            const name = propertyName(member.key);
            if (!name) continue;
            const ann = member.typeAnnotation ? member.typeAnnotation.typeAnnotation : null;
            addProp(propsMap, {
                name,
                dataType: formatTsType(typeCode, ann),
                required: !member.optional && !defaultsMap.has(name),
                defaultValue: defaultsMap.get(name) || '',
                optionalValues: extractTsUnionOptions(typeCode, ann)
            });
        }
    } else if (typeNode.type === 'TSTypeReference' && typeNode.typeName && typeNode.typeName.type === 'Identifier') {
        const ref = typeDecls.get(typeNode.typeName.name);
        if (!ref) return;
        if (ref.node.type === 'TSInterfaceDeclaration' && ref.node.body) {
            if (Array.isArray(ref.node.extends)) {
                for (const ext of ref.node.extends) {
                    if (ext.expression && ext.expression.type === 'Identifier') {
                        const baseRef = typeDecls.get(ext.expression.name);
                        if (baseRef) {
                            extractPropsFromTsType(
                                { type: 'TSTypeReference', typeName: { type: 'Identifier', name: ext.expression.name } },
                                baseRef.code, typeDecls, propsMap, defaultsMap
                            );
                        }
                    }
                }
            }
            extractPropsFromTsType(
                { type: 'TSTypeLiteral', members: ref.node.body.body || [] },
                ref.code, typeDecls, propsMap, defaultsMap
            );
        } else if (ref.node.type === 'TSTypeAliasDeclaration' && ref.node.typeAnnotation) {
            extractPropsFromTsType(ref.node.typeAnnotation, ref.code, typeDecls, propsMap, defaultsMap);
        }
    } else if (typeNode.type === 'TSIntersectionType' && Array.isArray(typeNode.types)) {
        for (const sub of typeNode.types) {
            extractPropsFromTsType(sub, typeCode, typeDecls, propsMap, defaultsMap);
        }
    }
}

function extractPropsFromRuntimeObject(objExpr, code, propsMap) {
    if (!objExpr) return;
    if (objExpr.type === 'ArrayExpression') {
        for (const elem of objExpr.elements || []) {
            if (elem && (elem.type === 'StringLiteral' || elem.type === 'Literal')) {
                addProp(propsMap, { name: String(elem.value), dataType: 'any', required: false, defaultValue: '', optionalValues: '' });
            }
        }
        return;
    }
    if (objExpr.type !== 'ObjectExpression') return;
    for (const prop of objExpr.properties || []) {
        if (prop.type !== 'ObjectProperty') continue;
        const name = propertyName(prop.key);
        if (!name) continue;
        const val = prop.value;
        if (val.type === 'Identifier' || val.type === 'ArrayExpression') {
            addProp(propsMap, { name, dataType: sourceSlice(code, val), required: false, defaultValue: '', optionalValues: '' });
        } else if (val.type === 'ObjectExpression') {
            let dataType = 'any';
            let required = false;
            let defaultValue = '';
            for (const sub of val.properties || []) {
                if (sub.type === 'ObjectProperty') {
                    const key = propertyName(sub.key);
                    if (key === 'type') dataType = sourceSlice(code, sub.value);
                    else if (key === 'required' && sub.value.type === 'BooleanLiteral') required = Boolean(sub.value.value);
                    else if (key === 'default') defaultValue = sourceSlice(code, sub.value);
                } else if (sub.type === 'ObjectMethod' && propertyName(sub.key) === 'default') {
                    defaultValue = sourceSlice(code, sub);
                }
            }
            addProp(propsMap, { name, dataType, required, defaultValue, optionalValues: '' });
        }
    }
}

function extractDefaultsMap(objExpr, code) {
    const map = new Map();
    if (!objExpr || objExpr.type !== 'ObjectExpression') return map;
    for (const prop of objExpr.properties || []) {
        if (prop.type === 'ObjectProperty') {
            const name = propertyName(prop.key);
            if (name) map.set(name, sourceSlice(code, prop.value));
        } else if (prop.type === 'ObjectMethod') {
            const name = propertyName(prop.key);
            if (name) map.set(name, sourceSlice(code, prop));
        }
    }
    return map;
}

function extractEmitsFromTsType(typeNode, typeCode, typeDecls, eventsMap) {
    if (!typeNode) return;
    if (typeNode.type === 'TSTypeLiteral' && Array.isArray(typeNode.members)) {
        for (const member of typeNode.members) {
            if (member.type === 'TSCallSignatureDeclaration') {
                const params = member.parameters || [];
                if (params.length > 0 && params[0].typeAnnotation && params[0].typeAnnotation.typeAnnotation) {
                    const firstType = params[0].typeAnnotation.typeAnnotation;
                    if (firstType.type === 'TSLiteralType' && firstType.literal) {
                        const evtName = stripOuterQuotes(sourceSlice(typeCode, firstType.literal));
                        const rest = params.slice(1).map(p => sourceSlice(typeCode, p)).join(', ');
                        const ret = member.typeAnnotation ? formatTsType(typeCode, member.typeAnnotation.typeAnnotation) : 'void';
                        addEvent(eventsMap, { name: evtName, callbackParams: rest, returnType: ret });
                    }
                }
            } else if (member.type === 'TSPropertySignature') {
                const evtName = propertyName(member.key);
                if (!evtName) continue;
                const ann = member.typeAnnotation ? member.typeAnnotation.typeAnnotation : null;
                const params = ann && ann.type === 'TSTupleType' && Array.isArray(ann.elementTypes)
                    ? ann.elementTypes.map(el => sourceSlice(typeCode, el)).join(', ')
                    : (ann ? sourceSlice(typeCode, ann) : '');
                addEvent(eventsMap, { name: evtName, callbackParams: params, returnType: 'void' });
            } else if (member.type === 'TSMethodSignature') {
                const evtName = propertyName(member.key);
                if (!evtName) continue;
                const params = (member.parameters || []).map(p => sourceSlice(typeCode, p)).join(', ');
                const ret = member.typeAnnotation ? formatTsType(typeCode, member.typeAnnotation.typeAnnotation) : 'void';
                addEvent(eventsMap, { name: evtName, callbackParams: params, returnType: ret });
            }
        }
    } else if (typeNode.type === 'TSTypeReference' && typeNode.typeName && typeNode.typeName.type === 'Identifier') {
        const ref = typeDecls.get(typeNode.typeName.name);
        if (!ref) return;
        if (ref.node.type === 'TSInterfaceDeclaration' && ref.node.body) {
            extractEmitsFromTsType({ type: 'TSTypeLiteral', members: ref.node.body.body || [] }, ref.code, typeDecls, eventsMap);
        } else if (ref.node.type === 'TSTypeAliasDeclaration') {
            extractEmitsFromTsType(ref.node.typeAnnotation, ref.code, typeDecls, eventsMap);
        }
    }
}

function extractSlotsFromTemplateAst(templateAst, slotsMap) {
    if (!templateAst) return;
    function visit(node) {
        if (!node || typeof node !== 'object') return;
        if (node.type === 1 && node.tag === 'slot') {
            let slotName = 'default';
            const props = [];
            for (const prop of node.props || []) {
                if (prop.type === 6) {
                    if (prop.name === 'name' && prop.value && prop.value.content) {
                        slotName = prop.value.content;
                    } else if (prop.name !== 'name') {
                        props.push(prop.name);
                    }
                } else if (prop.type === 7 && prop.arg && prop.arg.content) {
                    const argName = prop.arg.content;
                    if (argName !== 'name') props.push(argName);
                }
            }
            addSlot(slotsMap, { name: slotName, slotProps: props.join(', ') });
        }
        if (Array.isArray(node.children)) {
            for (const child of node.children) visit(child);
        }
    }
    visit(templateAst);
}

function extractCssVars(cssText, cssVarsMap) {
    if (!cssText) return;
    const declRegex = /(--[a-zA-Z0-9_-]+)\s*:\s*([^;{}\n]+)/g;
    let match;
    while ((match = declRegex.exec(cssText)) !== null) {
        const name = match[1];
        const value = match[2].trim();
        if (!cssVarsMap.has(name)) {
            cssVarsMap.set(name, { name, defaultValue: value.startsWith('var(') ? '' : value });
        }
    }
    const varRegex = /var\(\s*(--[a-zA-Z0-9_-]+)(?:\s*,\s*([^)]+))?\)/g;
    while ((match = varRegex.exec(cssText)) !== null) {
        const name = match[1];
        const fallback = match[2] ? match[2].trim() : '';
        if (!cssVarsMap.has(name)) {
            cssVarsMap.set(name, { name, defaultValue: fallback });
        } else if (!cssVarsMap.get(name).defaultValue && fallback) {
            cssVarsMap.set(name, { name, defaultValue: fallback });
        }
    }
}

function extractVue(compiler, sourceName, source, auxSources) {
    const parsed = compiler.parse(source, { filename: sourceName });
    const descriptor = parsed.descriptor;
    const propsMap = new Map();
    const eventsMap = new Map();
    const slotsMap = new Map();
    const methodsSet = new Set();
    const cssVarsMap = new Map();
    const depsSet = new Set();
    const typeDecls = new Map();

    // Index auxiliary type declarations first
    for (const aux of auxSources || []) {
        try {
            const auxAst = parseBabel(compiler, aux.content, aux.path || 'types.ts');
            collectTypeDeclarations(auxAst, aux.content, typeDecls);
        } catch (_) {
            // Skip unparseable auxiliary files gracefully.
        }
    }

    const scripts = [];
    if (descriptor.script && descriptor.script.content) {
        scripts.push({ code: descriptor.script.content, isSetup: false });
    }
    if (descriptor.scriptSetup && descriptor.scriptSetup.content) {
        scripts.push({ code: descriptor.scriptSetup.content, isSetup: true });
    }

    let isVue2 = false;
    for (const item of scripts) {
        const ast = parseBabel(compiler, item.code, sourceName);
        collectTypeDeclarations(ast, item.code, typeDecls);
    }

    for (const item of scripts) {
        const code = item.code;
        const ast = parseBabel(compiler, code, sourceName);
        if (/Vue\.extend\b|\$listeners\b|beforeDestroy\b|destroyed\b/.test(code) && !descriptor.scriptSetup) {
            isVue2 = true;
        }
        walkAst(ast, node => {
            if (node.type === 'ImportDeclaration' && node.source && typeof node.source.value === 'string') {
                if (isExternalPackage(node.source.value)) {
                    depsSet.add(normalizePackageName(node.source.value));
                }
            }
            if (node.type !== 'CallExpression' || !node.callee) return;
            const calleeName = node.callee.type === 'Identifier'
                ? node.callee.name
                : (node.callee.type === 'MemberExpression' && node.callee.property && node.callee.property.name);
            if (!calleeName) return;

            if (calleeName === 'withDefaults' && node.arguments && node.arguments.length >= 2) {
                const defaultsMap = extractDefaultsMap(node.arguments[1], code);
                const inner = node.arguments[0];
                if (inner && inner.type === 'CallExpression' && inner.typeParameters && inner.typeParameters.params) {
                    for (const tp of inner.typeParameters.params) {
                        extractPropsFromTsType(tp, code, typeDecls, propsMap, defaultsMap);
                    }
                }
            } else if (calleeName === 'defineProps') {
                if (node.typeParameters && node.typeParameters.params) {
                    for (const tp of node.typeParameters.params) {
                        extractPropsFromTsType(tp, code, typeDecls, propsMap, new Map());
                    }
                }
                if (node.arguments && node.arguments[0]) {
                    extractPropsFromRuntimeObject(node.arguments[0], code, propsMap);
                }
            } else if (calleeName === 'defineModel') {
                let modelName = 'modelValue';
                let optionArg = node.arguments && node.arguments[0];
                if (optionArg && (optionArg.type === 'StringLiteral' || optionArg.type === 'Literal')) {
                    modelName = String(optionArg.value);
                    optionArg = node.arguments[1];
                }
                let dataType = 'any';
                let defaultValue = '';
                let required = false;
                if (node.typeParameters && node.typeParameters.params && node.typeParameters.params[0]) {
                    dataType = formatTsType(code, node.typeParameters.params[0]);
                }
                if (optionArg && optionArg.type === 'ObjectExpression') {
                    for (const p of optionArg.properties || []) {
                        if (p.type !== 'ObjectProperty') continue;
                        const k = propertyName(p.key);
                        if (k === 'type') dataType = sourceSlice(code, p.value);
                        else if (k === 'default') defaultValue = sourceSlice(code, p.value);
                        else if (k === 'required' && p.value.type === 'BooleanLiteral') required = Boolean(p.value.value);
                    }
                }
                addProp(propsMap, { name: modelName, dataType, required, defaultValue, optionalValues: '' });
                addEvent(eventsMap, { name: 'update:' + modelName, callbackParams: modelName + ': ' + dataType, returnType: 'void' });
            } else if (calleeName === 'defineEmits') {
                if (node.typeParameters && node.typeParameters.params) {
                    for (const tp of node.typeParameters.params) {
                        extractEmitsFromTsType(tp, code, typeDecls, eventsMap);
                    }
                }
                if (node.arguments && node.arguments[0]) {
                    const arg = node.arguments[0];
                    if (arg.type === 'ArrayExpression') {
                        for (const el of arg.elements || []) {
                            if (el && (el.type === 'StringLiteral' || el.type === 'Literal')) {
                                addEvent(eventsMap, { name: String(el.value), callbackParams: '', returnType: 'void' });
                            }
                        }
                    } else if (arg.type === 'ObjectExpression') {
                        for (const p of arg.properties || []) {
                            const name = propertyName(p.key);
                            if (name) addEvent(eventsMap, { name, callbackParams: '', returnType: 'void' });
                        }
                    }
                }
            } else if (calleeName === 'defineSlots' && node.typeParameters && node.typeParameters.params) {
                const tp = node.typeParameters.params[0];
                if (tp && tp.type === 'TSTypeLiteral') {
                    for (const m of tp.members || []) {
                        const sName = propertyName(m.key);
                        if (!sName) continue;
                        const params = m.parameters ? m.parameters.map(p => sourceSlice(code, p)).join(', ') : '';
                        addSlot(slotsMap, { name: sName, slotProps: params });
                    }
                }
            } else if (calleeName === 'defineExpose' && node.arguments && node.arguments[0]) {
                const arg = node.arguments[0];
                if (arg.type === 'ObjectExpression') {
                    for (const p of arg.properties || []) {
                        const mName = propertyName(p.key);
                        if (mName) methodsSet.add(mName);
                    }
                }
            } else if (calleeName === 'emit' || calleeName === '$emit') {
                const first = node.arguments && node.arguments[0];
                if (first && (first.type === 'StringLiteral' || first.type === 'Literal')) {
                    addEvent(eventsMap, { name: String(first.value), callbackParams: '', returnType: 'void' });
                }
            } else if ((calleeName === 'defineComponent' || calleeName === 'extend') && node.arguments && node.arguments[0] && node.arguments[0].type === 'ObjectExpression') {
                extractOptionsObject(node.arguments[0], code, propsMap, eventsMap, methodsSet);
            }
        });

        // Handle export default { props, emits, expose }
        if (ast.program && Array.isArray(ast.program.body)) {
            for (const stmt of ast.program.body) {
                if (stmt.type === 'ExportDefaultDeclaration' && stmt.declaration && stmt.declaration.type === 'ObjectExpression') {
                    extractOptionsObject(stmt.declaration, code, propsMap, eventsMap, methodsSet);
                }
            }
        }
    }

    if (descriptor.template) {
        extractSlotsFromTemplateAst(descriptor.template.ast, slotsMap);
        const tpl = descriptor.template.content || '';
        const tplEmitRegex = /\$emit\(\s*['"]([^'"]+)['"]/g;
        let m;
        while ((m = tplEmitRegex.exec(tpl)) !== null) {
            addEvent(eventsMap, { name: m[1], callbackParams: '', returnType: 'void' });
        }
    }

    for (const style of descriptor.styles || []) {
        extractCssVars(style.content || '', cssVarsMap);
    }

    return {
        framework: isVue2 ? 'VUE2' : 'VUE3',
        props: Array.from(propsMap.values()),
        events: Array.from(eventsMap.values()),
        slots: Array.from(slotsMap.values()),
        methods: Array.from(methodsSet),
        cssVariables: Array.from(cssVarsMap.values()),
        dependencies: Array.from(depsSet)
    };
}

function extractOptionsObject(objExpr, code, propsMap, eventsMap, methodsSet) {
    if (!objExpr || objExpr.type !== 'ObjectExpression') return;
    for (const prop of objExpr.properties || []) {
        if (prop.type !== 'ObjectProperty') continue;
        const key = propertyName(prop.key);
        if (key === 'props') {
            extractPropsFromRuntimeObject(prop.value, code, propsMap);
        } else if (key === 'emits') {
            if (prop.value.type === 'ArrayExpression') {
                for (const el of prop.value.elements || []) {
                    if (el && (el.type === 'StringLiteral' || el.type === 'Literal')) {
                        addEvent(eventsMap, { name: String(el.value), callbackParams: '', returnType: 'void' });
                    }
                }
            } else if (prop.value.type === 'ObjectExpression') {
                for (const p of prop.value.properties || []) {
                    const name = propertyName(p.key);
                    if (name) addEvent(eventsMap, { name, callbackParams: '', returnType: 'void' });
                }
            }
        } else if (key === 'expose' && prop.value.type === 'ArrayExpression') {
            for (const el of prop.value.elements || []) {
                if (el && (el.type === 'StringLiteral' || el.type === 'Literal')) {
                    methodsSet.add(String(el.value));
                }
            }
        }
    }
}

function extractReact(compiler, sourceName, source, auxSources) {
    const propsMap = new Map();
    const eventsMap = new Map();
    const slotsMap = new Map();
    const methodsSet = new Set();
    const cssVarsMap = new Map();
    const depsSet = new Set();
    const typeDecls = new Map();

    for (const aux of auxSources || []) {
        try {
            if (/\.(css|scss|less)$/i.test(aux.path || '')) {
                extractCssVars(aux.content || '', cssVarsMap);
            } else {
                const auxAst = parseBabel(compiler, aux.content, aux.path || 'types.ts');
                collectTypeDeclarations(auxAst, aux.content, typeDecls);
            }
        } catch (_) {
            // Skip unparseable auxiliary files.
        }
    }

    const ast = parseBabel(compiler, source, sourceName);
    collectTypeDeclarations(ast, source, typeDecls);

    // Track object destructuring defaults in component parameters
    const destructuredDefaults = new Map();
    walkAst(ast, node => {
        if (node.type === 'ImportDeclaration' && node.source && typeof node.source.value === 'string') {
            if (isExternalPackage(node.source.value)) {
                depsSet.add(normalizePackageName(node.source.value));
            }
        }
        if (node.type === 'ObjectPattern' && Array.isArray(node.properties)) {
            for (const p of node.properties) {
                if (p.type === 'ObjectProperty' && p.value && p.value.type === 'AssignmentPattern') {
                    const name = propertyName(p.key);
                    if (name) destructuredDefaults.set(name, sourceSlice(source, p.value.right));
                }
            }
        }
        if (node.type === 'CallExpression' && node.callee && node.callee.type === 'Identifier'
            && node.callee.name === 'useImperativeHandle' && node.arguments && node.arguments[1]) {
            const factory = node.arguments[1];
            let returned = null;
            if (factory.body && factory.body.type === 'ObjectExpression') {
                returned = factory.body;
            } else if (factory.body && factory.body.type === 'BlockStatement') {
                for (const stmt of factory.body.body || []) {
                    if (stmt.type === 'ReturnStatement' && stmt.argument && stmt.argument.type === 'ObjectExpression') {
                        returned = stmt.argument;
                    }
                }
            }
            if (returned) {
                for (const p of returned.properties || []) {
                    const name = propertyName(p.key);
                    if (name) methodsSet.add(name);
                }
            }
        }
    });

    // Heuristic: pick conventional Props interface/type or function component parameter type
    for (const [name, entry] of typeDecls.entries()) {
        if (/Props$/i.test(name)) {
            extractPropsFromTsType(
                { type: 'TSTypeReference', typeName: { type: 'Identifier', name } },
                entry.code, typeDecls, propsMap, destructuredDefaults
            );
        }
    }
    walkAst(ast, node => {
        if ((node.type === 'FunctionDeclaration' || node.type === 'ArrowFunctionExpression' || node.type === 'FunctionExpression')
            && Array.isArray(node.params) && node.params.length > 0) {
            const first = node.params[0];
            if (first && first.typeAnnotation && first.typeAnnotation.typeAnnotation) {
                extractPropsFromTsType(first.typeAnnotation.typeAnnotation, source, typeDecls, propsMap, destructuredDefaults);
            }
        }
    });

    // Categorize children/ReactNode as slots and keep React callback props cleanly annotated
    if (propsMap.has('children')) {
        addSlot(slotsMap, { name: 'default', slotProps: 'children: ReactNode' });
    }
    extractCssVars(source, cssVarsMap);

    return {
        framework: 'REACT',
        props: Array.from(propsMap.values()),
        events: Array.from(eventsMap.values()),
        slots: Array.from(slotsMap.values()),
        methods: Array.from(methodsSet),
        cssVariables: Array.from(cssVarsMap.values()),
        dependencies: Array.from(depsSet)
    };
}

function main() {
    const raw = fs.readFileSync(0, 'utf8');
    const input = JSON.parse(raw || '{}');
    const compiler = loadCompilerSfc(input.toolDirectory || '');
    const sourceName = String(input.sourceName || 'Component.vue');
    const source = String(input.source || '');
    const auxSources = Array.isArray(input.auxiliarySources) ? input.auxiliarySources : [];
    const result = /\.vue$/i.test(sourceName)
        ? extractVue(compiler, sourceName, source, auxSources)
        : extractReact(compiler, sourceName, source, auxSources);
    process.stdout.write(JSON.stringify(result));
}

try {
    main();
} catch (error) {
    process.stderr.write(error && error.stack ? error.stack : String(error));
    process.exitCode = 1;
}
