extends Node3D

const LANES := [-4.5, -1.5, 1.5, 4.5]
const SEGMENT := 12.0
const TRAFFIC_COUNT := 10
const SAVE_PATH := "user://record.save"

var player: Node3D
var camera: Camera3D
var traffic: Array = []
var scenery: Array = []
var speed := 0.0
var nitro := 100.0
var score := 0.0
var record := 0
var running := false

var info: Label
var nitro_bar: ProgressBar
var menu: VBoxContainer
var title: Label
var buttons := {}


func _ready() -> void:
	randomize()
	_load_record()
	_build_world()
	_build_ui()


func _material(color: Color, glow := 0.0) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = color
	if glow > 0.0:
		m.emission_enabled = true
		m.emission = color
		m.emission_energy_multiplier = glow
	return m


func _box(parent: Node, size: Vector3, pos: Vector3, mat: Material) -> MeshInstance3D:
	var mesh := BoxMesh.new()
	mesh.size = size
	var node := MeshInstance3D.new()
	node.mesh = mesh
	node.material_override = mat
	node.position = pos
	parent.add_child(node)
	return node


func _make_car(color: Color) -> Node3D:
	var car := Node3D.new()
	_box(car, Vector3(1.8, 0.5, 3.8), Vector3(0, 0.6, 0), _material(color, 0.25))
	_box(car, Vector3(1.5, 0.45, 1.8), Vector3(0, 1.05, 0.2), _material(Color(0.05, 0.08, 0.15)))
	var wheel := _material(Color(0.02, 0.02, 0.02))
	for x in [-0.95, 0.95]:
		for z in [-1.25, 1.25]:
			_box(car, Vector3(0.3, 0.65, 0.75), Vector3(x, 0.35, z), wheel)
	for x in [-0.6, 0.6]:
		_box(car, Vector3(0.4, 0.15, 0.05), Vector3(x, 0.65, 1.93), _material(Color.RED, 3.0))
		_box(car, Vector3(0.4, 0.15, 0.05), Vector3(x, 0.65, -1.93), _material(Color.WHITE, 3.0))
	add_child(car)
	return car


func _build_world() -> void:
	var env := Environment.new()
	env.background_mode = Environment.BG_COLOR
	env.background_color = Color(0.015, 0.01, 0.05)
	env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
	env.ambient_light_color = Color(0.4, 0.45, 0.7)
	env.fog_enabled = true
	env.fog_light_color = Color(0.08, 0.03, 0.15)
	env.fog_density = 0.012
	var world := WorldEnvironment.new()
	world.environment = env
	add_child(world)

	var moon := DirectionalLight3D.new()
	moon.rotation_degrees = Vector3(-50, 30, 0)
	moon.light_energy = 0.7
	add_child(moon)

	_box(self, Vector3(13, 0.2, 400), Vector3(0, -0.1, -170), _material(Color(0.06, 0.06, 0.08)))
	_box(self, Vector3(0.2, 0.3, 400), Vector3(-6.5, 0.15, -170), _material(Color(0, 0.9, 1), 2.5))
	_box(self, Vector3(0.2, 0.3, 400), Vector3(6.5, 0.15, -170), _material(Color(1, 0.1, 0.7), 2.5))

	var line := _material(Color(0.8, 0.8, 0.9), 0.8)
	for i in 28:
		var row := Node3D.new()
		row.position.z = 20.0 - i * SEGMENT
		add_child(row)
		for x in [-3.0, 0.0, 3.0]:
			_box(row, Vector3(0.15, 0.02, 4), Vector3(x, 0.02, 0), line)
		for side in [-1.0, 1.0]:
			var h := randf_range(4.0, 18.0)
			var x: float = side * randf_range(12.0, 18.0)
			_box(row, Vector3(5, h, 7), Vector3(x, h / 2.0, 0), _material(Color(0.04, 0.04, 0.1)))
			var neon := Color.from_hsv(randf_range(0.5, 0.9), 0.9, 1.0)
			_box(row, Vector3(5.1, 0.2, 7.1), Vector3(x, h * 0.75, 0), _material(neon, 2.0))
		scenery.append(row)

	player = _make_car(Color(1.0, 0.45, 0.0))
	player.position.x = LANES[2]

	for i in TRAFFIC_COUNT:
		var car := _make_car(Color.from_hsv(randf(), 0.7, 0.8))
		traffic.append({"node": car, "speed": 0.0, "passed": false})
	_reset_traffic()

	camera = Camera3D.new()
	camera.position = Vector3(0, 4.2, 8.5)
	camera.rotation_degrees.x = -17
	camera.fov = 68
	add_child(camera)
	camera.current = true


func _reset_traffic() -> void:
	for i in traffic.size():
		_place(traffic[i], -35.0 - i * 28.0)


# Одна машина на каждые 28 метров, чтобы было место для манёвра.
func _place(item: Dictionary, z: float) -> void:
	item.node.position = Vector3(LANES.pick_random(), 0, z)
	item.speed = 16.0
	item.passed = false


func _build_ui() -> void:
	var layer := CanvasLayer.new()
	add_child(layer)
	var root := Control.new()
	root.set_anchors_preset(Control.PRESET_FULL_RECT)
	root.mouse_filter = Control.MOUSE_FILTER_IGNORE
	layer.add_child(root)

	info = Label.new()
	info.position = Vector2(30, 20)
	info.add_theme_font_size_override("font_size", 32)
	root.add_child(info)

	nitro_bar = ProgressBar.new()
	nitro_bar.position = Vector2(30, 120)
	nitro_bar.size = Vector2(260, 28)
	root.add_child(nitro_bar)

	_touch_button(root, "left", "<", Vector2(0, 1), Vector2(30, -190))
	_touch_button(root, "right", ">", Vector2(0, 1), Vector2(220, -190))
	_touch_button(root, "brake", "ТОРМОЗ", Vector2(1, 1), Vector2(-370, -190))
	_touch_button(root, "nitro", "НИТРО", Vector2(1, 1), Vector2(-190, -190))

	menu = VBoxContainer.new()
	menu.set_anchors_and_offsets_preset(Control.PRESET_CENTER)
	menu.grow_horizontal = Control.GROW_DIRECTION_BOTH
	menu.grow_vertical = Control.GROW_DIRECTION_BOTH
	menu.add_theme_constant_override("separation", 24)
	root.add_child(menu)

	title = Label.new()
	title.text = "НЕОНОВАЯ ТРАССА\nРекорд: %d" % record
	title.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	title.add_theme_font_size_override("font_size", 52)
	menu.add_child(title)

	var start := Button.new()
	start.text = "СТАРТ"
	start.custom_minimum_size = Vector2(360, 100)
	start.add_theme_font_size_override("font_size", 40)
	start.pressed.connect(_start)
	menu.add_child(start)


# TouchScreenButton поддерживает несколько пальцев: можно рулить и жать нитро.
func _touch_button(root: Control, key: String, text: String, anchor: Vector2, offset: Vector2) -> void:
	var holder := Control.new()
	holder.anchor_left = anchor.x
	holder.anchor_right = anchor.x
	holder.anchor_top = anchor.y
	holder.anchor_bottom = anchor.y
	holder.offset_left = offset.x
	holder.offset_top = offset.y
	holder.mouse_filter = Control.MOUSE_FILTER_IGNORE
	root.add_child(holder)

	var panel := ColorRect.new()
	panel.size = Vector2(160, 150)
	panel.color = Color(0.2, 0.7, 1.0, 0.22)
	panel.mouse_filter = Control.MOUSE_FILTER_IGNORE
	holder.add_child(panel)

	var label := Label.new()
	label.text = text
	label.size = panel.size
	label.horizontal_alignment = HORIZONTAL_ALIGNMENT_CENTER
	label.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	label.add_theme_font_size_override("font_size", 30)
	panel.add_child(label)

	var touch := TouchScreenButton.new()
	var shape := RectangleShape2D.new()
	shape.size = panel.size
	touch.shape = shape
	touch.position = panel.size / 2.0
	holder.add_child(touch)
	buttons[key] = touch


func _held(key: String, keyboard: Key) -> bool:
	return buttons[key].is_pressed() or Input.is_key_pressed(keyboard)


func _start() -> void:
	menu.hide()
	_reset_traffic()
	player.position.x = LANES[2]
	speed = 25.0
	nitro = 100.0
	score = 0.0
	running = true


func _crash() -> void:
	running = false
	speed = 0.0
	if int(score) > record:
		record = int(score)
		_save_record()
	title.text = "АВАРИЯ!\nОчки: %d\nРекорд: %d" % [int(score), record]
	menu.show()
	Input.vibrate_handheld(300)


func _process(delta: float) -> void:
	delta = min(delta, 0.05)
	if running:
		_drive(delta)
	info.text = "Скорость: %d км/ч\nОчки: %d" % [int(speed * 3.6), int(score)]
	nitro_bar.value = nitro
	camera.position.x = lerp(camera.position.x, player.position.x * 0.6, 6.0 * delta)


func _drive(delta: float) -> void:
	var boost := _held("nitro", KEY_UP) and nitro > 0.0
	var braking := _held("brake", KEY_DOWN)
	var target := 38.0 + minf(score / 250.0, 18.0)
	if boost:
		target += 25.0
		nitro = max(nitro - 30.0 * delta, 0.0)
	else:
		nitro = min(nitro + 6.0 * delta, 100.0)
	if braking:
		target = 18.0
	speed = move_toward(speed, target, (45.0 if braking else 22.0) * delta)
	camera.fov = lerp(camera.fov, 82.0 if boost else 68.0, 4.0 * delta)

	var steer := float(_held("right", KEY_RIGHT)) - float(_held("left", KEY_LEFT))
	player.position.x = clamp(player.position.x + steer * 11.0 * delta, -5.4, 5.4)
	player.rotation.y = lerp(player.rotation.y, -steer * 0.14, 10.0 * delta)
	score += speed * delta

	for row in scenery:
		row.position.z += speed * delta
		if row.position.z > 20.0:
			row.position.z -= scenery.size() * SEGMENT

	for item in traffic:
		var car: Node3D = item.node
		car.position.z += (speed - item.speed) * delta
		var dx: float = abs(car.position.x - player.position.x)
		if dx < 1.75 and abs(car.position.z) < 3.6:
			_crash()
			return
		# Бонус за рискованный обгон
		if not item.passed and car.position.z > 0.0:
			item.passed = true
			if dx < 3.1:
				score += 100.0
				nitro = min(nitro + 15.0, 100.0)
		if car.position.z > 15.0:
			_place(item, car.position.z - TRAFFIC_COUNT * 28.0)


func _load_record() -> void:
	if FileAccess.file_exists(SAVE_PATH):
		var f := FileAccess.open(SAVE_PATH, FileAccess.READ)
		if f:
			record = f.get_32()


func _save_record() -> void:
	var f := FileAccess.open(SAVE_PATH, FileAccess.WRITE)
	if f:
		f.store_32(record)
