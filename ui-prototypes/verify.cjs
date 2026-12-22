const { chromium } = require('../web/node_modules/playwright');
const fs = require('node:fs');
const path = require('node:path');

(async () => {
  const launchOptions = {headless:true};
  if (process.env.PIANO_PREVIEW_BROWSER) launchOptions.executablePath = process.env.PIANO_PREVIEW_BROWSER;
  const browser = await chromium.launch(launchOptions);
  const out = path.join(__dirname, 'screenshots');
  fs.mkdirSync(out, {recursive:true});
  const page = await browser.newPage({viewport:{width:1440,height:1000},deviceScaleFactor:1});
  const errors = [];
  page.on('pageerror',e=>errors.push(e.message));
  await page.goto('http://127.0.0.1:4178/');
  await page.screenshot({path:path.join(out,'00-concepts.png'),fullPage:true});
  const report = [];
  for (const theme of ['paper','night','garden']) {
    for (const route of ['library','detail','practice','score','player','settings','favorites','downloads']) {
      await page.goto(`http://127.0.0.1:4178/app.html?theme=${theme}#${route}`);
      await page.waitForTimeout(90);
      const overflow = await page.evaluate(()=>({vw:innerWidth,doc:document.documentElement.scrollWidth,height:document.documentElement.scrollHeight}));
      const mainVisible = await page.locator('main').isVisible();
      report.push({theme,route,viewport:1440,overflow:overflow.doc>overflow.vw,mainVisible});
      if (['library','detail','practice','score','player','settings'].includes(route)) {
        await page.screenshot({path:path.join(out,`${theme}-${route}.png`),fullPage:true});
      }
    }
    for (const width of [1024,768,390]) {
      await page.setViewportSize({width,height:width===390?844:1024});
      for (const route of ['library','detail','practice','score','player','settings']) {
        await page.goto(`http://127.0.0.1:4178/app.html?theme=${theme}#${route}`);
        const overflow=await page.evaluate(()=>({vw:innerWidth,doc:document.documentElement.scrollWidth}));
        report.push({theme,route,viewport:width,overflow:overflow.doc>overflow.vw});
        if(width===390)await page.screenshot({path:path.join(out,`${theme}-${route}-mobile.png`),fullPage:true});
      }
    }
    await page.setViewportSize({width:1440,height:1000});
  }

  await page.goto('http://127.0.0.1:4178/app.html?theme=paper#library');
  await page.getByRole('searchbox',{name:'搜索曲目'}).fill('月光');
  if(await page.locator('.score-card').count()!==1)throw Error('Search did not filter scores');
  await page.getByRole('button',{name:'查看月光奏鸣曲'}).click();
  if(!page.url().endsWith('#detail'))throw Error('Detail navigation failed');
  await page.getByRole('button',{name:'继续练习',exact:true}).click();
  await page.getByRole('button',{name:'AB 循环',exact:true}).click();
  await page.locator('#loop-a').fill('9');
  await page.locator('#loop-b').fill('9');
  await page.getByRole('button',{name:'开始循环练习'}).click();
  if(!await page.getByRole('button',{name:'第 9–9 小节'}).isVisible())throw Error('Single measure loop failed');
  await page.getByRole('button',{name:'音源设置',exact:true}).click();
  await page.getByRole('button',{name:'关闭音频 安静地看谱，在自己的琴上弹'}).click();
  await page.getByRole('button',{name:'播放',exact:true}).click();
  await page.waitForTimeout(250);
  if(!await page.getByRole('button',{name:'暂停',exact:true}).isVisible())throw Error('Play did not switch state');
  await page.getByRole('button',{name:'暂停',exact:true}).click();
  await page.getByRole('button',{name:'五线谱',exact:true}).click();
  await page.getByRole('button',{name:'左手',exact:true}).click();
  if(!await page.locator('.sheet-scroll').evaluate(el=>el.classList.contains('show-left')))throw Error('Hand selection failed');
  await page.getByRole('button',{name:'单页',exact:true}).click();
  if(await page.locator('.sheet-paper').count()!==2)throw Error('Double page selection failed');
  await page.locator('#page-select').selectOption('library');
  await page.getByRole('button',{name:'导入曲谱',exact:true}).click();
  await page.screenshot({path:path.join(out,'paper-import.png'),fullPage:true});
  await page.getByRole('button',{name:'体验示例导入'}).click();
  await page.waitForTimeout(1100);
  await page.getByRole('button',{name:'打开曲目',exact:true}).click();
  if(!await page.locator('.detail-info>h2').getByText('小步舞曲').isVisible())throw Error('Import sample failed');
  await page.locator('#page-select').selectOption('settings');
  await page.getByRole('button',{name:'曲库与连接',exact:true}).click();
  await page.getByRole('button',{name:'管理服务器连接'}).click();
  await page.locator('#server-url').fill('not a url');
  await page.getByRole('button',{name:'保存连接'}).click();
  if(!await page.getByText('请先输入有效的服务器地址').isVisible())throw Error('Invalid URL not blocked');
  await page.getByRole('button',{name:'关闭弹窗',exact:true}).click();
  await page.locator('#review-state').selectOption('empty');
  if(!await page.getByRole('heading',{name:'你的第一首，从这里开始。'}).isVisible())throw Error('Empty state failed');
  await page.locator('#review-state').selectOption('error');
  if(!await page.getByRole('button',{name:'重新连接',exact:true}).isVisible())throw Error('Error state failed');
  await page.getByRole('button',{name:'重新连接',exact:true}).click();
  if(!await page.locator('.library-hero').isVisible())throw Error('Retry failed');
  fs.writeFileSync(path.join(out,'verification.json'),JSON.stringify({checks:report,errors,interactionChecks:'passed'},null,2));
  console.log(JSON.stringify({screens:report.length,overflows:report.filter(x=>x.overflow),errors,interactionChecks:'passed'},null,2));
  await browser.close();
})().catch(e=>{console.error(e);process.exit(1);});
