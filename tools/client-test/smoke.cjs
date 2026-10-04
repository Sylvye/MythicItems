const mineflayer = require('mineflayer');
const fs = require('fs');
const path = require('path');
const queue = path.resolve(__dirname,'../../test-server/commands.txt');
const wait = ms => new Promise(r=>setTimeout(r,ms));
const cmd = async s => { fs.appendFileSync(queue,s+'\n'); await wait(400); };
const bot = mineflayer.createBot({host:'127.0.0.1',port:25576,username:'MythicTest',auth:'offline',version:'26.2'});
bot.on('error',e=>console.error('CLIENT ERROR',e));
bot.on('kicked',reason=>console.error('KICKED',reason));
bot.on('messagestr',text=>console.log('CHAT',text));
bot.once('spawn',async()=>{
 try {
  console.log('CONNECTED',bot.version);
  await cmd('op MythicTest'); await cmd('gamerule minecraft:advance_time false'); await cmd('time set night');
  await cmd('fill -10 98 -10 10 98 10 minecraft:stone');await cmd('tp MythicTest 0 99 0');await cmd('setblock 2 99 0 minecraft:crafting_table');
  await cmd('give MythicTest minecraft:prismarine_bricks 4');await cmd('give MythicTest minecraft:conduit 4');await cmd('give MythicTest minecraft:heart_of_the_sea 1');
  await wait(1500);console.log('INVENTORY',bot.inventory.items().map(s=>[s.name,s.count]));
  const table=bot.blockAt(bot.entity.position.offset(2,0,0));
  const opened=new Promise(r=>bot.once('windowOpen',r));await bot.activateBlock(table);const win=await opened;console.log('WINDOW',win.type,win.inventoryStart,win.inventoryEnd);
  for(let slot=1;slot<=9;slot++){
   const name=slot===5?'heart_of_the_sea':slot%2===1?'prismarine_bricks':'conduit';
   const stack=win.slots.slice(win.inventoryStart,win.inventoryEnd).find(s=>s?.name===name);
   if(!stack)throw new Error('Missing '+name);
   await bot.transfer({window:win,itemType:stack.type,metadata:stack.metadata,count:1,sourceStart:win.inventoryStart,sourceEnd:win.inventoryEnd,destStart:slot,destEnd:slot+1});
  }
  await wait(800);console.log('RESULT',JSON.stringify(win.slots[0]));await bot.clickWindow(0,0,0);await wait(800);
  // Place the crafted cursor item into an ordinary inventory slot.
  await bot.clickWindow(win.inventoryStart,0,0);await bot.closeWindow(win);await wait(1200);
  console.log('AFTER CRAFT',JSON.stringify(bot.inventory.items()));
  if(!bot.inventory.items().some(i=>i.name==='paper'))throw new Error('Craft did not grant guardian');
  const paper=bot.inventory.items().find(i=>i.name==='paper');await bot.equip(paper,'hand');
  await cmd('setblock 0 100 5 minecraft:stone');await bot.lookAt(bot.entity.position.offset(0,1,5));bot.setControlState('sneak',true);bot.activateItem();await wait(4500);bot.deactivateItem();bot.setControlState('sneak',false);await wait(800);
  console.log('BEAM BLOCK',bot.blockAt(bot.entity.position.offset(0,1,5))?.name);
  await cmd('clear MythicTest');await wait(800);if(!bot.inventory.items().some(i=>i.name==='paper'))throw new Error('Clear destroyed protected artifact');
  console.log('CLEAR RECOVERY PASS');
  await bot.tossStack(bot.inventory.items().find(i=>i.name==='paper'));await wait(1000);
  console.log('DROPPED',bot.inventory.items().map(i=>i.name));console.log('SMOKE PASS');
 } catch(e){console.error('SMOKE FAIL',e);process.exitCode=1;}
 finally {bot.quit();setTimeout(()=>process.exit(process.exitCode||0),1000);}
});
setTimeout(()=>{console.error('CLIENT TIMEOUT');bot.quit();process.exit(1);},60000).unref();
