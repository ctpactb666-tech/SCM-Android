"""Bounded live forwarding. No mailbox, disk writes, payload logging or broadcast."""
import asyncio
import re
from aiohttp import web, WSMsgType

MAX_FRAME=384*1024
MAX_SOCKETS=32
MIB=1024*1024

def install_live_pipe(app,service,run_db,enabled):
    from party_android_chat import ChatError
    links={}
    reserved=set()
    next_global=0.0

    async def live(request):
        nonlocal next_global
        if not enabled(): raise web.HTTPServiceUnavailable()
        auth=request.headers.get('Authorization','')
        if not re.fullmatch(r'Bearer [a-zA-Z0-9_-]{43}',auth): raise web.HTTPUnauthorized()
        peer=request.headers.get('X-SCM-Peer','')
        if not re.fullmatch('[1-9][0-9]{0,18}',peer): raise web.HTTPBadRequest()
        args=dict(peer=int(peer),target=request.headers.get('X-SCM-Target',''))
        async def identity():
            return await run_db(service.call,auth[7:],'_direct_live',args,operation_label='android.direct.live')
        try: key=await identity()
        except ChatError as e: return web.json_response({'error':e.code},status=e.status)
        if key in reserved: raise web.HTTPConflict()
        if len(reserved)>=MAX_SOCKETS or sum(k[0]==key[0] for k in reserved)>=4:
            raise web.HTTPTooManyRequests()
        reserved.add(key)
        reverse=key[::-1]
        ws=web.WebSocketResponse(heartbeat=18,max_msg_size=MAX_FRAME,compress=False,timeout=2)
        other=None
        ready=asyncio.Event()
        loop=asyncio.get_running_loop()
        try:
            await ws.prepare(request)
            links[key]=(ws,ready)
            if reverse in links: links[reverse][1].set()
            else: await asyncio.wait_for(ready.wait(),32)
            if reverse not in links: return ws
            other=links[reverse][0]
            if await identity()!=key: return ws
            await ws.send_str('ready')
            next_check=loop.time()+20
            next_local=0.0
            while not ws.closed and not other.closed:
                msg=await ws.receive(timeout=25)
                if msg.type!=WSMsgType.BINARY or not 16<=len(msg.data)<MAX_FRAME: break
                now=loop.time()
                if now>=next_check:
                    if await identity()!=key: break
                    next_check=now+20
                # Shape each direction to 2 MiB/s and the process to 8 MiB/s.
                # Reserve slots on this event loop; wait before reading the next frame.
                start=max(now,next_local,next_global)
                size=max(4096,len(msg.data))
                next_global=max(now,next_global)+size/(8*MIB)
                next_local=start+max(0.02,size/(2*MIB))
                if start>now: await asyncio.sleep(start-now)
                if links.get(reverse,(None,))[0] is not other: break
                await asyncio.wait_for(other.send_bytes(msg.data),8)
                del msg
        except (ChatError,asyncio.TimeoutError,ConnectionError,OSError,RuntimeError):
            if not ws.prepared: return web.Response(status=503)
        finally:
            links.pop(key,None)
            reserved.discard(key)
            if other is not None and not other.closed: await other.close()
            if ws.prepared and not ws.closed: await ws.close()
        return ws

    async def shutdown(_):
        await asyncio.gather(*(ws.close() for ws,_ in list(links.values())),return_exceptions=True)
    app.on_shutdown.append(shutdown)
    app.router.add_get('/api/party/android/direct-live',live)
