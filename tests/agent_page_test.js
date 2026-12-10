const { chromium } = require('playwright');
const fs = require('fs');
const LIB = fs.readFileSync(require('path').join(__dirname,'../app/src/main/assets/xp_agent.js'), 'utf8');

const PAGE = `<!doctype html><html><head><meta charset="utf-8"><title>t</title>
<style>body{font:16px sans-serif;margin:8px} .box{margin:6px 0}</style></head><body>
<h1>测试页</h1>
<a href="javascript:void(0)" id="lnk" onclick="document.title='link-clicked';return false">登录</a>
<div class="box"><button id="b1" aria-label="搜索">🔍</button>
<input id="q" placeholder="搜索框"> <input id="pw" type="password" placeholder="密码" value="secret123"></div>
<div class="box"><input id="rq" placeholder="受控输入"><span id="rout"></span></div>
<textarea id="ta" placeholder="备注"></textarea>
<select id="sel" aria-label="水果"><option value="a">苹果</option><option value="b">香蕉</option></select>
<input type="checkbox" id="cb"><label for="cb">同意条款</label>
<div id="ce" contenteditable="true" role="textbox" aria-label="聊天输入" style="border:1px solid #888;min-height:30px"></div>
<button id="send" onclick="document.getElementById('out').textContent='sent:'+document.getElementById('ce').textContent">发送</button>
<div id="out"></div>
<my-comp></my-comp>
<iframe id="fr" srcdoc="<button id='ib' onclick=&quot;parent.document.title='iframe-clicked'&quot;>框内按钮</button>" style="width:200px;height:50px"></iframe>
<div id="hid" style="display:none"><button>隐藏按钮</button></div>
<div style="height:2200px;background:linear-gradient(#fff,#ddd)">长内容</div>
<button id="bottom" onclick="document.title='bottom-clicked'">页面底部按钮</button>
<script>
class C extends HTMLElement{connectedCallback(){const r=this.attachShadow({mode:'open'});r.innerHTML='<button id="sb">影子按钮</button>';r.getElementById('sb').onclick=()=>document.title='shadow-clicked';}}
customElements.define('my-comp',C);
// React 风格受控输入：在实例上拦截 value，用于检测是否绕过了原生 setter
(function(){const rq=document.getElementById('rq');const proto=HTMLInputElement.prototype;
 const d=Object.getOwnPropertyDescriptor(proto,'value');let tracked='';
 Object.defineProperty(rq,'value',{get(){return d.get.call(rq)},set(v){tracked=v;d.set.call(rq,v)},configurable:true});
 rq.addEventListener('input',()=>{document.getElementById('rout').textContent=(d.get.call(rq)!==tracked)?'react-saw-change':'react-ignored';});})();
document.getElementById('q').addEventListener('input',e=>{window.__qInputs=(window.__qInputs||0)+1});
</script></body></html>`;

const COVER = `<!doctype html><html><body>
<button id="under" style="position:absolute;left:20px;top:100px;width:120px;height:40px">被遮住的按钮</button>
<div style="position:fixed;inset:0;background:rgba(0,0,0,.5);z-index:10"><button id="ok" style="position:absolute;left:40px;top:300px;width:120px;height:40px">弹窗确定</button></div>
<div role="dialog" aria-modal="true" style="position:fixed;left:0;top:0;width:1px;height:1px"></div>
</body></html>`;

let pass = 0, fail = 0;
function check(name, cond, extra) {
  if (cond) { pass++; console.log('  PASS', name); }
  else { fail++; console.log('  FAIL', name, extra !== undefined ? '→ ' + JSON.stringify(extra) : ''); }
}
const run = (page, expr) => page.evaluate(LIB + '\n;' + expr);   // 与 Java 端 AgentScript.wrap 相同的拼接方式

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 390, height: 800 }, isMobile: false });
  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(String(e)));
  await page.setContent(PAGE);
  await page.waitForTimeout(200);

  console.log('快照');
  let snap = await run(page, 'window.__xpa.snapshot()');
  const lines = snap.elements.map(e => e.line);
  console.log(lines.map(l => '    ' + l).join('\n'));
  const byName = n => snap.elements.find(e => e.name === n || e.line.indexOf('"' + n + '"') >= 0);
  check('列出链接「登录」', !!byName('登录'));
  check('列出 aria-label 按钮「搜索」', !!byName('搜索'));
  check('密码框被标记 pw 且不泄露内容', snap.elements.some(e => e.pw) && !JSON.stringify(snap).includes('secret123'));
  check('列出 Shadow DOM 里的按钮', !!byName('影子按钮'));
  check('列出同源 iframe 里的按钮', !!byName('框内按钮'));
  check('不列出 display:none 的按钮', !byName('隐藏按钮'));
  check('屏幕外的底部按钮不列出，但 below>0', !byName('页面底部按钮') && snap.below > 0, snap.below);
  check('contenteditable 被识别为 textbox', snap.elements.some(e => e.kind === 'textbox'));
  check('select 带出选项', snap.elements.some(e => e.line.indexOf('香蕉') >= 0));
  check('url/title/ready 正常', snap.url.startsWith('about:') || snap.url.length > 0, snap.url);
  check('脚本重复注入是幂等的（版本相同不重建）', await page.evaluate(LIB + '\n;(function(){var a=window.__xpa;return a.v===4})()'));

  const id = n => byName(n).id;

  console.log('动作');
  let r = await run(page, 'window.__xpa.act({type:"click",id:' + id('登录') + '})');
  check('click 链接触发 onclick', r.ok && (await page.title()) === 'link-clicked', r);

  r = await run(page, 'window.__xpa.act({type:"type",id:' + id('搜索框') + ',text:"你好 world"})');
  check('type 写入普通输入框', r.ok && (await page.inputValue('#q')) === '你好 world', r);
  check('type 触发了 input 事件', (await page.evaluate('window.__qInputs')) >= 1);

  r = await run(page, 'window.__xpa.act({type:"type",id:' + id('受控输入') + ',text:"abc"})');
  check('type 对 React 风格受控输入有效（走原生 setter）', (await page.textContent('#rout')) === 'react-saw-change', await page.textContent('#rout'));

  r = await run(page, 'window.__xpa.act({type:"type",id:' + id('备注') + ',text:"多行\\n文字"})');
  check('type 写入 textarea', (await page.inputValue('#ta')) === '多行\n文字', await page.inputValue('#ta'));

  r = await run(page, 'window.__xpa.act({type:"type",id:' + id('聊天输入') + ',text:"hello gemini"})');
  check('type 写入 contenteditable', (await page.textContent('#ce')) === 'hello gemini', await page.textContent('#ce'));
  r = await run(page, 'window.__xpa.act({type:"click",id:' + id('发送') + '})');
  check('随后点击「发送」读到输入内容', (await page.textContent('#out')) === 'sent:hello gemini', await page.textContent('#out'));

  r = await run(page, 'window.__xpa.act({type:"type",id:' + id('聊天输入') + ',text:"第二条"})');
  check('再次 type 会替换而不是追加', (await page.textContent('#ce')) === '第二条', await page.textContent('#ce'));

  r = await run(page, 'window.__xpa.act({type:"select",id:' + id('水果') + ',value:"香蕉"})');
  check('select 选择选项', r.ok && (await page.inputValue('#sel')) === 'b', r);

  r = await run(page, 'window.__xpa.act({type:"click",id:' + id('同意条款') + '})').catch(e => ({ ok: false, msg: String(e) }));
  console.log('    (checkbox 元素:', JSON.stringify(snap.elements.find(e => e.kind === 'checkbox')), ')');

  r = await run(page, 'window.__xpa.act({type:"click",id:' + id('影子按钮') + '})');
  check('click Shadow DOM 按钮', (await page.title()) === 'shadow-clicked', r);
  r = await run(page, 'window.__xpa.act({type:"click",id:' + id('框内按钮') + '})');
  check('click iframe 内按钮', (await page.title()) === 'iframe-clicked', r);

  r = await run(page, 'window.__xpa.act({type:"click",id:999})');
  check('不存在的 id 返回明确错误而不是抛异常', r.ok === false && /不存在/.test(r.msg), r);

  console.log('高亮');
  await run(page, 'window.__xpa.act({type:"click",id:' + id('搜索') + '})');
  check('点击后出现高亮框', (await page.$('#__xpa_hl')) !== null);
  await page.waitForTimeout(1900);
  check('高亮框会自动消失', (await page.$('#__xpa_hl')) === null);

  console.log('滚动 / 读取 / 稳定');
  r = await run(page, 'window.__xpa.act({type:"scroll",direction:"down"})');
  check('scroll down 有效', r.ok && /已滚动/.test(r.msg), r);
  r = await run(page, 'window.__xpa.act({type:"scroll",direction:"bottom"})');
  const snap2 = await run(page, 'window.__xpa.snapshot()');
  check('滚到底后底部按钮出现', snap2.elements.some(e => e.name === '页面底部按钮'));
  check('滚动位置被报告', snap2.scrollY > 500, snap2.scrollY);
  r = await run(page, 'window.__xpa.act({type:"scroll",direction:"bottom"})');
  check('已到底再滚动会明确告知', /没有滚动/.test(r.msg), r);
  const bid = snap2.elements.find(e => e.name === '页面底部按钮').id;
  r = await run(page, 'window.__xpa.act({type:"click",id:' + bid + '})');
  check('click 底部按钮（含 scrollIntoView）', (await page.title()) === 'bottom-clicked', r);
  r = await run(page, 'window.__xpa.act({type:"read",id:' + bid + '})');
  check('read 返回元素文字', r.ok && r.msg === '页面底部按钮', r);
  r = await run(page, 'window.__xpa.act({type:"read"})');
  check('read 无 id 返回整页文字', r.ok && r.msg.indexOf('测试页') >= 0, r.msg.slice(0, 40));
  const st = await run(page, 'window.__xpa.settle()');
  check('settle 返回 ready/quiet', st.ready === 'complete' && typeof st.quiet === 'number', st);

  console.log('遮罩 / 弹窗');
  await page.setContent(COVER);
  const cs = await run(page, 'window.__xpa.snapshot()');
  console.log(cs.elements.map(e => '    ' + e.line).join('\n'));
  check('被遮罩盖住的按钮不列出', !cs.elements.some(e => e.name === '被遮住的按钮'));
  check('遮罩上的「弹窗确定」可见', cs.elements.some(e => e.name === '弹窗确定'));
  check('检测到弹窗', cs.dialog === true);

  console.log('页面无异常');
  check('没有 JS 异常', errors.length === 0, errors);

  await browser.close();
  console.log(`\n结果：${pass} 通过，${fail} 失败`);
  process.exit(fail ? 1 : 0);
})().catch(e => { console.error('测试脚本异常', e); process.exit(2); });
