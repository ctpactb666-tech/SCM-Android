package com.scm.party

import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.*
import com.badlogic.gdx.utils.viewport.FitViewport

internal class ScmCityEngine(private val city: CityGeometry, private val ownedModel: String? = null, private val initialFuel: Float = 100f, private val save: ScmCitySave? = null, private val integrityLog: ScmCityIntegrityLog? = null, private val venues: Map<String,CityVenue> = emptyMap(), private val sync:ScmCitySync?=null, private val initialSelf:org.json.JSONObject?=null, private val initialSnapshot:org.json.JSONObject?=null): ApplicationAdapter() {
    private lateinit var world: World
    private lateinit var player: Body
    private lateinit var shapes: ShapeRenderer
    private lateinit var viewport: FitViewport
    private lateinit var batch: SpriteBatch
    private lateinit var character: Texture
    private lateinit var frames: Array<Array<TextureRegion>>
    private lateinit var vehicle: Body
    private lateinit var vehicleTexture: Texture
    private lateinit var vehicleFrames: Array<Array<TextureRegion>>
    private lateinit var font: com.badlogic.gdx.graphics.g2d.BitmapFont
    private val drive = ScmCityDrive()
    private val models = listOf("compact","sedan","sport","g_class","gt_r","hyper")
    private val caps = floatArrayOf(230f,280f,340f,245f,370f,400f)
    private var modelIndex = models.indexOf(ownedModel).takeIf { it >= 0 } ?: 1
    private var fuel = initialFuel.coerceIn(0f,100f)
    private var modelHeld = false
    private var driving = false
    private var speed = 0f
    private var heading = 0f
    private var actionHeld = false
    private var facing = 0
    private var walkingAngle=0.0
    private var drivingSeconds=0.0
    private var serverCondition=100f
    private val networkObstacles=mutableListOf<Body>()
    private var pointer = -1
    private val anchor = Vector2()
    private val stick = Vector2()
    private var gait = 0f
    private val previous = Vector2()
    private val hud = OrthographicCamera()
    private val direction = Vector2()
    private var accumulator = 0f
    private var saveElapsed = 0f
    private val antiCheat = ScmCityAntiCheat()
    private var integrityElapsed = 0f
    private var integrityBlocked = false
    private val reportedFindings = mutableSetOf<String>()
    private val unit = 0.02f
    private var previewRoom:CityVenue?=null
    private var previewPosition=VenuePoint(0f,0f)
    private val networkScope=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+kotlinx.coroutines.Dispatchers.IO)
    private var venueScene:ScmCityVenueScene?=null
    private var transition=false
    private var motionElapsed=0f
    private var venueMessage=""
    private var closed=false
    private var networkError=false
    private var remotePeers=org.json.JSONArray()
    private var remoteCars=org.json.JSONArray()
    private var traffic=org.json.JSONArray()
    private var worldState=org.json.JSONObject()
    private val remotePositions=mutableMapOf<Long,Vector2>()
    private var retryDelay=0f
    private var failures=0
    private fun network(work:suspend ()->org.json.JSONObject?,done:(org.json.JSONObject)->Unit){
        if(transition)return
        transition=true
        networkScope.launch {
            try{
                val result=work()
                Gdx.app.postRunnable { if(!closed){transition=false;networkError=false;failures=0;retryDelay=0f;if(result!=null){remotePeers=result.optJSONArray("peers") ?: org.json.JSONArray();remoteCars=result.optJSONArray("vehicles") ?: org.json.JSONArray();traffic=result.optJSONArray("traffic") ?: org.json.JSONArray();worldState=result.optJSONObject("world") ?: org.json.JSONObject();runCatching{done(result)}.onFailure{networkError=true}}} }
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){Gdx.app.postRunnable{if(!closed){transition=false;networkError=true;failures=(failures+1).coerceAtMost(5);retryDelay=(1 shl failures).toFloat().coerceAtMost(30f)}}}
        }
    }
    private fun applyCityPosition(self:org.json.JSONObject){
        val x=self.getDouble("x").toFloat();val y=self.getDouble("y").toFloat()
        require(x.isFinite() && y.isFinite())
        val model=self.optString("driving")
        driving=model in models
        player.isActive=!driving
        if(driving){
            modelIndex=models.indexOf(model)
            heading=-self.optDouble("angle",0.0).toFloat()
            serverCondition=self.optDouble("condition",100.0).toFloat().coerceIn(0f,100f)
            vehicle.setTransform(x*unit,(city.height-y)*unit,heading)
            vehicle.setLinearVelocity(0f,0f)
        }else{
            player.setTransform(x*unit,(city.height-y)*unit,0f)
            player.setLinearVelocity(0f,0f)
        }
        antiCheat.reset()
    }
    private fun rebuildNetworkObstacles(){
        networkObstacles.forEach{world.destroyBody(it)}
        networkObstacles.clear()
        if(sync==null)return
        val hidden=worldState.optJSONArray("hidden_cars") ?: org.json.JSONArray()
        val movingCars=org.json.JSONArray()
        for(i in 0 until remotePeers.length()){
            val peer=remotePeers.optJSONObject(i) ?: continue
            val model=peer.optString("driving")
            if(model in models)movingCars.put(org.json.JSONObject(peer.toString()).put("owner",peer.optLong("uid")).put("item",model))
        }
        for(group in listOf(remoteCars,traffic,movingCars)){
            for(i in 0 until group.length()){
                val car=group.optJSONObject(i) ?: continue
                if((0 until hidden.length()).any{j->val h=hidden.optJSONObject(j);h!=null && h.optLong("owner")==car.optLong("owner") && h.optString("item")==car.optString("item")})continue
                val x=car.optDouble("x").toFloat();val y=car.optDouble("y").toFloat();val angle=car.optDouble("angle",0.0).toFloat()
                if(!x.isFinite() || !y.isFinite() || !angle.isFinite() || x !in 0f..city.width || y !in 0f..city.height)continue
                val body=world.createBody(BodyDef().apply{position.set(x*unit,(city.height-y)*unit);this.angle=-angle})
                val shape=PolygonShape();shape.setAsBox(28f*unit,14f*unit)
                body.createFixture(shape,0f);shape.dispose();networkObstacles.add(body)
            }
        }
    }
    private fun reconcileDriving(result:org.json.JSONObject){
        val self=result.getJSONObject("self")
        if(self.optString("scene")!="city")return
        applyCityPosition(self)
        vehicle.isActive=sync==null || driving
        rebuildNetworkObstacles()
        if(driving){
            fuel=result.optJSONObject("state")?.optJSONObject("fuel")?.optDouble(models[modelIndex],fuel.toDouble())?.toFloat()?.coerceIn(0f,100f) ?: fuel
        }else speed=0f
    }
    private val roomCamera=OrthographicCamera()
    private fun renderVenuePreview(room:CityVenue,action:Boolean,radius:Float){
        if(venueScene==null)previewPosition=room.move(previewPosition,stick.x*3f*Gdx.graphics.deltaTime.coerceIn(0f,.05f),stick.y*3f*Gdx.graphics.deltaTime.coerceIn(0f,.05f))
        val scene=venueScene
        if(scene!=null){
            if(!transition){
                if(!networkError)scene.update(stick.x,stick.y,Gdx.graphics.deltaTime)
                previewPosition=scene.position
                motionElapsed+=Gdx.graphics.deltaTime.coerceIn(0f,.1f)
                if(motionElapsed>=1f && !action && retryDelay<=0f){
                    motionElapsed=0f
                    val p=scene.position
                    network({sync?.move(p.x.toDouble(),p.y.toDouble(),0.0,0.0)}){result->
                        scene.reconcile(result)
                        previewPosition=scene.position
                    }
                }
                if(!networkError && action && !actionHeld && room.nearExit(previewPosition)){
                    network({scene.leave()}){result->
                        applyCityPosition(result.getJSONObject("self"))
                        previewRoom=null;venueScene=null
                    }
                }else if(!networkError && action && !actionHeld && scene.nearby()?.path!=null){
                    network({scene.interact()}){result->
                        scene.reconcile(result)
                        previewPosition=scene.position
                        venueMessage="Interaction confirmed"
                    }
                }
            }
        }else if(action && !actionHeld && room.nearExit(previewPosition))previewRoom=null
        if(!room.free(previewPosition)){
            integrityBlocked=true
            runCatching{integrityLog?.append(ScmCityAntiCheat.Finding("venue_position_invalid",true))}
        }
        actionHeld=action
        Gdx.gl.glViewport(0,0,Gdx.graphics.width,Gdx.graphics.height)
        Gdx.gl.glClearColor(.08f,.15f,.13f,1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        val aspect=Gdx.graphics.width.toFloat()/Gdx.graphics.height.coerceAtLeast(1)
        val w=maxOf(room.width,room.height*aspect)
        roomCamera.setToOrtho(true,w,w/aspect)
        roomCamera.position.set(room.width/2,room.height/2,0f)
        roomCamera.update()
        ScmCityVenueRenderer(shapes).draw(room,previewPosition,roomCamera.combined)
        shapes.projectionMatrix=hud.combined
        shapes.begin(ShapeRenderer.ShapeType.Line)
        shapes.setColor(.85f,.72f,.45f,1f)
        val cx=if(pointer>=0)anchor.x else radius*1.6f
        val cy=if(pointer>=0)anchor.y else Gdx.graphics.height-radius*1.6f
        shapes.circle(cx,cy,radius,32)
        shapes.circle(cx+stick.x*radius,cy+stick.y*radius,radius*.35f,24)
        shapes.end()
        batch.projectionMatrix=hud.combined
        batch.begin()
        font.draw(batch,(if(venueScene!=null) "ONLINE: " else "LOCAL PREVIEW: ")+room.id,20f,40f)
        if(venueMessage.isNotEmpty())font.draw(batch,venueMessage,20f,70f)
        font.draw(batch,if(room.nearExit(previewPosition))"EXIT" else room.nearby(previewPosition)?.kind ?: "WALK",Gdx.graphics.width*.7f,Gdx.graphics.height*.3f)
        batch.end()
    }


    private fun loadCityTexture(path:String):Texture {
        val bitmap=Gdx.files.internal(path).read().use {
            android.graphics.BitmapFactory.decodeStream(it)
        } ?: error("Cannot decode City asset: $path")
        try {
            val pixels=IntArray(bitmap.width*bitmap.height)
            bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            val pixmap=com.badlogic.gdx.graphics.Pixmap(bitmap.width,bitmap.height,com.badlogic.gdx.graphics.Pixmap.Format.RGBA8888)
            try {
                val buffer=pixmap.pixels
                for(p in pixels){
                    buffer.put((p shr 16).toByte());buffer.put((p shr 8).toByte())
                    buffer.put(p.toByte());buffer.put((p ushr 24).toByte())
                }
                buffer.rewind()
                return Texture(pixmap)
            } finally { pixmap.dispose() }
        } finally { bitmap.recycle() }
    }

    override fun create() {
        cityInstrumentationSignals().forEach { finding ->
            runCatching { integrityLog?.append(finding) }
        }
        Box2D.init()
        world = World(Vector2.Zero, true)
        shapes = ShapeRenderer()
        batch = SpriteBatch()
        character = loadCityTexture("city_art/characters-v27.webp")
        character.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        frames = TextureRegion.split(character, character.width/4, character.height/2)
        viewport = FitViewport(24f, 16f, OrthographicCamera())
        city.plots.filter { it.solid }.forEach { p ->
            val body = world.createBody(BodyDef().apply {
                position.set((p.x+p.w/2)*unit,(city.height-p.y-p.h/2)*unit)
            })
            val shape = PolygonShape()
            shape.setAsBox(p.w*unit/2,p.h*unit/2)
            body.createFixture(shape,0f)
            shape.dispose()
        }
        player = world.createBody(BodyDef().apply {
            type = BodyDef.BodyType.DynamicBody
            fixedRotation = true
            bullet = true
            position.set(40f*unit,(city.height-40f)*unit)
        })
        val circle = CircleShape()
        circle.radius = 8f*unit
        player.createFixture(circle,1f)
        circle.dispose()
        vehicleTexture = loadCityTexture("city_art/vehicles-v27.webp")
        vehicleTexture.setFilter(Texture.TextureFilter.Linear,Texture.TextureFilter.Linear)
        vehicleFrames = TextureRegion.split(vehicleTexture,vehicleTexture.width/8,vehicleTexture.height/6)
        font = com.badlogic.gdx.graphics.g2d.BitmapFont(true)
        vehicle = world.createBody(BodyDef().apply {
            type = BodyDef.BodyType.DynamicBody
            bullet = true
            position.set(90f*unit,(city.height-40f)*unit)
        })
        val carShape = PolygonShape()
        carShape.setAsBox(28f*unit,14f*unit)
        vehicle.createFixture(carShape,2f)
        carShape.dispose()
        vehicle.isActive=sync==null
        if(sync==null && ownedModel==null) save?.read()?.let { data ->
            val x=data.getDouble("x").toFloat(); val y=data.getDouble("y").toFloat()
            if(x in 40f..(city.width-40f) && y in 40f..(city.height-40f) && city.plots.none { it.solid && x in (it.x-40f)..(it.x+it.w+40f) && y in (it.y-40f)..(it.y+it.h+40f) }) {
                modelIndex=models.indexOf(data.getString("model")).coerceAtLeast(0)
                fuel=data.getDouble("fuel").toFloat()
                heading=data.getDouble("heading").toFloat()
                vehicle.setTransform(x*unit,(city.height-y)*unit,heading)
                player.setTransform((x-38f)*unit,(city.height-y)*unit,0f)
            }
        }
        initialSnapshot?.let { snapshot ->
            remotePeers=snapshot.optJSONArray("peers") ?: org.json.JSONArray()
            remoteCars=snapshot.optJSONArray("vehicles") ?: org.json.JSONArray()
            traffic=snapshot.optJSONArray("traffic") ?: org.json.JSONArray()
            worldState=snapshot.optJSONObject("world") ?: org.json.JSONObject()
        }
        initialSelf?.let { self ->
            val room=venues[self.optString("scene").removePrefix("venue:")]
            if(self.optString("scene")=="city"){
                if(initialSnapshot!=null)reconcileDriving(initialSnapshot) else applyCityPosition(self)
            }
            else if(room!=null && sync!=null){
                val scene=ScmCityVenueScene(room,ScmCityVenueRenderer(shapes),sync)
                scene.reconcile(org.json.JSONObject().put("self",self))
                venueScene=scene;previewRoom=room;previewPosition=scene.position
            }
        }
    }

    override fun resize(width: Int,height: Int) { viewport.update(width,height); hud.setToOrtho(true,width.toFloat(),height.toFloat()); pointer = -1 }

    override fun render() {
        if(integrityBlocked) {
            Gdx.gl.glClearColor(.12f,.04f,.04f,1f)
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
            Gdx.gl.glViewport(0,0,Gdx.graphics.width,Gdx.graphics.height)
            batch.projectionMatrix=hud.combined
            batch.begin()
            font.draw(batch,"Integrity check failed. Return to SCM Party.",20f,50f)
            batch.end()
            return
        }
        retryDelay=(retryDelay-Gdx.graphics.deltaTime.coerceIn(0f,.1f)).coerceAtLeast(0f)
        direction.setZero()
        if (pointer >= 0 && !Gdx.input.isTouched(pointer)) pointer = -1
        if (pointer < 0) {
            for (i in 0..9) {
                if (Gdx.input.isTouched(i) && Gdx.input.getX(i) < Gdx.graphics.width*0.55f && Gdx.input.getY(i) > Gdx.graphics.height*0.45f) {
                    pointer = i
                    anchor.set(Gdx.input.getX(i).toFloat(),Gdx.input.getY(i).toFloat())
                    break
                }
            }
        }
        val radius = (Gdx.graphics.width.coerceAtMost(Gdx.graphics.height)*0.12f).coerceAtLeast(32f)
        stick.setZero()
        if (pointer >= 0) {
            stick.set(Gdx.input.getX(pointer)-anchor.x,Gdx.input.getY(pointer)-anchor.y).scl(1f/radius).limit(1f)
            if (stick.len() > 0.12f) direction.set(stick.x,-stick.y).scl(55f*unit)
        }
        previous.set(player.position)
        if (direction.len2() > 0.001f) {
            facing = if (kotlin.math.abs(direction.x) > kotlin.math.abs(direction.y)) {
                if (direction.x > 0) 2 else 3
            } else if (direction.y > 0) 1 else 0
        }
        var action = false
        var brake = false
        var selectModel = false
        for (i in 0..9) if (Gdx.input.isTouched(i) && i != pointer && Gdx.input.getX(i)>Gdx.graphics.width*.65f) {
            if(Gdx.input.getY(i)<Gdx.graphics.height*.18f) selectModel=true else if(Gdx.input.getY(i)<Gdx.graphics.height*.55f) action=true else brake=true
        }
        val entrance=if(!driving) city.entrances.filter{venues.containsKey(it.venue)}.minByOrNull {
            kotlin.math.hypot(player.position.x/unit-it.x,city.height-player.position.y/unit-it.y)
        }?.takeIf { kotlin.math.hypot(player.position.x/unit-it.x,city.height-player.position.y/unit-it.y)<145f } else null
        if(!networkError && !transition && previewRoom==null && action && !actionHeld && entrance!=null && player.position.dst(vehicle.position)>=85f*unit){
            val room=venues.getValue(entrance.venue)
            if(sync!=null){
                val scene=ScmCityVenueScene(room,ScmCityVenueRenderer(shapes),sync)
                val x=(player.position.x/unit).toDouble()
                val y=(city.height-player.position.y/unit).toDouble()
                network({scene.enter(x,y,0.0)}){venueScene=scene;previewRoom=room;previewPosition=scene.position;venueMessage=""}
            }else{
                previewRoom=room
                previewPosition=VenuePoint(room.exit.x,room.exit.y-1f)
            }
            actionHeld=true
        }
        previewRoom?.let { renderVenuePreview(it,action,radius);return }
        if(transition || networkError){action=false;selectModel=false;brake=true;direction.setZero();stick.setZero()}
        if(sync==null && ownedModel == null && selectModel && !modelHeld && !driving && player.position.dst(vehicle.position)<85f*unit) {
            modelIndex=(modelIndex+1)%models.size
            fuel=100f
        }
        modelHeld=selectModel
        if(action && !actionHeld && sync!=null && !transition){
            val item=if(driving) "" else ownedModel
            if(item!=null && (!driving || kotlin.math.abs(speed)<5f)){
                val p=if(driving)vehicle.position else player.position
                val x=(p.x/unit).toDouble();val y=(city.height-p.y/unit).toDouble()
                val angle=if(driving)-heading.toDouble() else walkingAngle
                val elapsed=drivingSeconds;drivingSeconds=0.0
                val operation=ScmCitySync.operation("drive",item)
                network({sync.move(x,y,angle,elapsed);sync.action(operation)}){result->reconcileDriving(result)}
            }
        }else if(action && !actionHeld && sync==null) {
            if(!driving && player.position.dst(vehicle.position)<85f*unit) {
                driving=true
                player.isActive=false
            } else if(driving && kotlin.math.abs(speed)<5f) {
                val exit = Vector2(vehicle.position).add(-kotlin.math.sin(heading)*40f*unit,kotlin.math.cos(heading)*40f*unit)
                if(exit.x in 8f*unit..(city.width-8f)*unit && exit.y in 8f*unit..(city.height-8f)*unit &&
                    city.plots.none { it.solid && exit.x/unit in (it.x-8f)..(it.x+it.w+8f) && city.height-exit.y/unit in (it.y-8f)..(it.y+it.h+8f) }) {
                    driving=false
                    player.setTransform(exit,0f)
                    player.isActive=true
                }
            }
        }
        actionHeld=action
        if(!driving) player.linearVelocity = direction
        if(transition){player.setLinearVelocity(0f,0f);vehicle.setLinearVelocity(0f,0f)}
        accumulator += Gdx.graphics.deltaTime.coerceIn(0f,0.1f)
        while (accumulator >= 1f/60f && !transition && !networkError) {
            if(driving) {
                val cap=if(fuel>0f) caps[modelIndex]*(.2f+.8f*serverCondition/100f) else 24f
                speed=drive.update(models[modelIndex],speed,cap,-stick.y,brake,fuel>0f,1f/60f)
                if(kotlin.math.abs(speed)>1f){fuel=(fuel-100f/1200f/60f).coerceAtLeast(0f);drivingSeconds=(drivingSeconds+1.0/60).coerceAtMost(12.0)}
                heading-=stick.x*(speed/cap)*2.2f/60f
                vehicle.setTransform(vehicle.position,heading)
                vehicle.setLinearVelocity(kotlin.math.cos(heading)*speed*unit,kotlin.math.sin(heading)*speed*unit)
            }
            world.step(1f/60f,6,2)
            if(driving) {
                speed=vehicle.linearVelocity.dot(kotlin.math.cos(heading),kotlin.math.sin(heading))/unit
                val p=vehicle.position
                val x=p.x.coerceIn(30f*unit,(city.width-30f)*unit)
                val y=p.y.coerceIn(30f*unit,(city.height-30f)*unit)
                if(x!=p.x||y!=p.y){vehicle.setTransform(x,y,heading);speed=0f}
            }
            val p = player.position
            val x = p.x.coerceIn(8f*unit,(city.width-8f)*unit)
            val y = p.y.coerceIn(8f*unit,(city.height-8f)*unit)
            if (x != p.x || y != p.y) player.setTransform(x,y,0f)
            accumulator -= 1f/60f
        }
        if(transition || networkError)accumulator=0f
        integrityElapsed += Gdx.graphics.deltaTime.coerceIn(0f,.1f)
        if(integrityElapsed>=.5f) {
            integrityElapsed=0f
            val p=if(driving) vehicle.position else player.position
            val cap=if(driving) (if(fuel>0f) caps[modelIndex]*(.2f+.8f*serverCondition/100f) else 24f) else 55f
            val findings=antiCheat.inspect(p.x/unit,city.height-p.y/unit,if(driving) speed else 0f,fuel,cap,city.width,city.height)
            findings.forEach {
                if(reportedFindings.add(it.code)) {
                    Gdx.app.error("SCM-City-Integrity",it.code)
                    runCatching { integrityLog?.append(it) }.onFailure { error ->
                        Gdx.app.error("SCM-City-Integrity","Journal write failed",error)
                    }
                }
            }
            // Bounds violations stop this local session; they are not proof of account abuse.
            if(findings.any { it.severe }) {
                integrityBlocked=true
                player.setLinearVelocity(0f,0f)
                vehicle.setLinearVelocity(0f,0f)
                return
            }
        }
        if(sync!=null && !transition){
            motionElapsed+=Gdx.graphics.deltaTime.coerceIn(0f,.1f)
            if(motionElapsed>=1f && retryDelay<=0f){
                motionElapsed=0f
                val p=if(driving)vehicle.position else player.position
                val x=(p.x/unit).toDouble()
                val y=(city.height-p.y/unit).toDouble()
                val angle=if(driving)-heading.toDouble() else if(direction.len2()>0.001f) kotlin.math.atan2(-direction.y,direction.x).toDouble() else walkingAngle
                if(!driving)walkingAngle=angle
                val elapsed=drivingSeconds;drivingSeconds=0.0
                network({sync.move(x,y,angle,elapsed)}){result->reconcileDriving(result)}
            }
        }
        saveElapsed += Gdx.graphics.deltaTime.coerceIn(0f,.1f)
        if(saveElapsed>=15f){saveElapsed=0f;persist()}
        gait += previous.dst(player.position)/unit/7f
        val focus = if(driving) vehicle.position else player.position
        viewport.camera.position.set(focus.x,focus.y,0f)
        viewport.camera.update()
        Gdx.gl.glClearColor(0.08f,0.15f,0.13f,1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        viewport.apply()
        shapes.projectionMatrix = viewport.camera.combined
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        fun groundRect(x:Float,y:Float,w:Float,h:Float) {
            shapes.rect(x*unit,(city.height-y-h)*unit,w*unit,h*unit)
        }
        shapes.setColor(.714f,.741f,.643f,1f)
        groundRect(0f,0f,city.width,city.height)
        for(pad in listOf(16f,0f)) {
            for(r in city.roads) {
                val horizontal=r.y1==r.y2
                val half=r.half+pad
                if(pad>0f) shapes.setColor(.702f,.694f,.635f,1f)
                else if(r.kind=="driveway") shapes.setColor(.478f,.522f,.506f,1f)
                else shapes.setColor(.302f,.357f,.376f,1f)
                groundRect(minOf(r.x1,r.x2)-if(horizontal) 0f else half,
                    minOf(r.y1,r.y2)-if(horizontal) half else 0f,
                    if(horizontal) kotlin.math.abs(r.x2-r.x1) else half*2,
                    if(horizontal) half*2 else kotlin.math.abs(r.y2-r.y1))
            }
        }
        shapes.setColor(.894f,.875f,.776f,1f)
        for(r in city.roads.filter { it.kind=="street" }) {
            val horizontal=r.y1==r.y2
            val lo=if(horizontal) minOf(r.x1,r.x2) else minOf(r.y1,r.y2)
            val hi=if(horizontal) maxOf(r.x1,r.x2) else maxOf(r.y1,r.y2)
            var t=kotlin.math.ceil(lo/64f)*64f
            while(t+30f<hi) {
                val crossing=city.roads.any { o ->
                    if(horizontal && o.x1==o.x2) t+30f>=o.x1-o.half-8f && t<=o.x1+o.half+8f && r.y1 in minOf(o.y1,o.y2)..maxOf(o.y1,o.y2)
                    else if(!horizontal && o.y1==o.y2) t+30f>=o.y1-o.half-8f && t<=o.y1+o.half+8f && r.x1 in minOf(o.x1,o.x2)..maxOf(o.x1,o.x2)
                    else false
                }
                if(!crossing) {
                    if(horizontal) groundRect(t,r.y1-1f,30f,2f)
                    else groundRect(r.x1-1f,t,2f,30f)
                }
                t+=64f
            }
        }
        for (p in city.plots) {
            shapes.setColor(((p.color shr 16) and 255).toFloat()/255f,((p.color shr 8) and 255).toFloat()/255f,(p.color and 255).toFloat()/255f,1f)
            shapes.rect(p.x*unit,(city.height-p.y-p.h)*unit,p.w*unit,p.h*unit)
        }
        shapes.end()
        batch.projectionMatrix = viewport.camera.combined
        val frame = frames[0][facing]
        val height = 48f*unit
        val width = height*frame.regionWidth/frame.regionHeight
        batch.begin()
        val bob = if (direction.len2()>0.001f) kotlin.math.sin(gait*2f)*1.5f*unit else 0f
        if(!driving) batch.draw(frame,player.position.x-width/2,player.position.y-4f*unit+bob,width,height)
        val carFrame=vehicleFrames[modelIndex][((kotlin.math.round(-heading/(kotlin.math.PI.toFloat()/4f)).toInt()%8)+8)%8]
        val carWidth=70f*unit
        val carHeight=carWidth*carFrame.regionHeight/carFrame.regionWidth
        if(sync==null || driving)batch.draw(carFrame,vehicle.position.x-carWidth/2,vehicle.position.y-carHeight/2,carWidth,carHeight)
        if(sync!=null){
            val hidden=worldState.optJSONArray("hidden_cars") ?: org.json.JSONArray()
            fun isHidden(car:org.json.JSONObject):Boolean=(0 until hidden.length()).any{ i->
                val h=hidden.optJSONObject(i)
                h!=null && h.optLong("owner")==car.optLong("owner") && h.optString("item")==car.optString("item")
            }
            for(i in 0 until traffic.length()){
                val car=traffic.optJSONObject(i) ?: continue
                if(!isHidden(car))drawRemoteCar(car,car.optString("model"))
            }
            for(group in listOf("npcs","police")){
                val people=worldState.optJSONArray(group) ?: continue
                for(i in 0 until people.length()){
                    val npc=people.optJSONObject(i) ?: continue
                    drawWorldPerson(npc)
                }
            }
            for(i in 0 until remoteCars.length()){ 
                val car=remoteCars.optJSONObject(i) ?: continue
                if(!isHidden(car))drawRemoteCar(car,car.optString("item"))
            }
            val activePeers=mutableSetOf<Long>()
            for(i in 0 until remotePeers.length()){ 
                val peer=remotePeers.optJSONObject(i) ?: continue
                val uid=peer.optLong("uid",0L)
                val px=peer.optDouble("x").toFloat();val py=peer.optDouble("y").toFloat()
                if(uid<=0L || !px.isFinite() || !py.isFinite())continue
                activePeers.add(uid)
                val position=remotePositions.getOrPut(uid){Vector2(px,py)}
                if(position.dst(px,py)>450f)position.set(px,py) else position.lerp(Vector2(px,py),(Gdx.graphics.deltaTime*6f).coerceIn(0f,1f))
                val visual=org.json.JSONObject(peer.toString()).put("x",position.x.toDouble()).put("y",position.y.toDouble())
                val model=peer.optString("driving")
                if(model in models)drawRemoteCar(visual,model) else {
                    val x=position.x;val y=position.y
                    if(x.isFinite() && y.isFinite() && x in 0f..city.width && y in 0f..city.height){
                        val a=peer.optDouble("angle",0.0)
                        val f=if(kotlin.math.abs(kotlin.math.cos(a))>.72) if(kotlin.math.cos(a)>0)2 else 3 else if(kotlin.math.sin(a)<0)1 else 0
                        val sprite=frames[if(peer.optJSONObject("appearance")?.optString("gender")=="female")1 else 0][f]
                        val w=height*sprite.regionWidth/sprite.regionHeight
                        batch.draw(sprite,x*unit-w/2,(city.height-y)*unit-4f*unit,w,height)
                    }
                }
            }
            remotePositions.keys.retainAll(activePeers)
        }
        batch.end()
        Gdx.gl.glViewport(0,0,Gdx.graphics.width,Gdx.graphics.height)
        shapes.projectionMatrix = hud.combined
        shapes.begin(ShapeRenderer.ShapeType.Line)
        shapes.setColor(0.85f,0.72f,0.45f,1f)
        val cx = if (pointer >= 0) anchor.x else radius*1.6f
        val cy = if (pointer >= 0) anchor.y else Gdx.graphics.height-radius*1.6f
        shapes.circle(cx,cy,radius,48)
        shapes.circle(cx+stick.x*radius,cy+stick.y*radius,radius*0.35f,32)
        shapes.end()
        batch.projectionMatrix = hud.combined
        batch.begin()
        if(networkError)font.draw(batch,"Connection interrupted",20f,70f)
        if(!driving) font.draw(batch,(if(sync==null) "LOCAL TEST: " else "ONLINE: ")+(ownedModel ?: if(sync==null)models[modelIndex] else "WALK"),Gdx.graphics.width*.65f,Gdx.graphics.height*.12f)
        font.draw(batch,if(driving) "EXIT (stop first)" else "ENTER CAR",Gdx.graphics.width*.70f,Gdx.graphics.height*.30f)
        if(driving) font.draw(batch,"Condition "+serverCondition.toInt()+"%",20f,100f)
        if(driving) font.draw(batch,"BRAKE  |  "+(kotlin.math.abs(speed)*.22f).toInt()+" km/h  "+drive.gearLabel+"  "+drive.rpm.toInt()+" rpm | Fuel "+fuel.toInt()+"%",Gdx.graphics.width*.65f,Gdx.graphics.height*.80f)
        if(entrance!=null && player.position.dst(vehicle.position)>=85f*unit) font.draw(batch,"ENTER "+entrance.venue,Gdx.graphics.width*.60f,Gdx.graphics.height*.12f)
        batch.end()
    }

    private fun drawWorldPerson(person:org.json.JSONObject){
        val x=person.optDouble("x").toFloat();val y=person.optDouble("y").toFloat();val a=person.optDouble("angle",0.0)
        if(!x.isFinite() || !y.isFinite() || !a.isFinite() || x !in 0f..city.width || y !in 0f..city.height)return
        if(person.optDouble("health",100.0)<=0)return
        val f=if(kotlin.math.abs(kotlin.math.cos(a))>.72) if(kotlin.math.cos(a)>0)2 else 3 else if(kotlin.math.sin(a)<0)1 else 0
        val sprite=frames[if(person.optJSONObject("appearance")?.optString("gender")=="female")1 else 0][f]
        val h=48f*unit;val w=h*sprite.regionWidth/sprite.regionHeight
        batch.draw(sprite,x*unit-w/2,(city.height-y)*unit-4f*unit,w,h)
    }

    private fun drawRemoteCar(car:org.json.JSONObject,model:String){
        val index=models.indexOf(model);if(index<0)return
        val x=car.optDouble("x").toFloat();val y=car.optDouble("y").toFloat();val a=car.optDouble("angle",0.0)
        if(!x.isFinite() || !y.isFinite() || !a.isFinite() || x !in 0f..city.width || y !in 0f..city.height)return
        val sprite=vehicleFrames[index][((kotlin.math.round(a/(kotlin.math.PI/4)).toInt()%8)+8)%8]
        val w=70f*unit;val h=w*sprite.regionHeight/sprite.regionWidth
        batch.draw(sprite,x*unit-w/2,(city.height-y)*unit-h/2,w,h)
    }

    private fun persist() {
        if(integrityBlocked || sync!=null || ownedModel!=null || !::vehicle.isInitialized) return
        runCatching { save?.write(vehicle.position.x/unit,city.height-vehicle.position.y/unit,heading,models[modelIndex],fuel) }
    }
    override fun pause() { persist(); pointer=-1; stick.setZero(); antiCheat.reset() }
    override fun resume() { antiCheat.reset() }
    override fun dispose() { closed=true;networkScope.cancel();font.dispose(); vehicleTexture.dispose(); batch.dispose(); character.dispose(); shapes.dispose(); world.dispose() }
}
