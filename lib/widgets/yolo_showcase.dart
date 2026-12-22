// Ultralytics 🚀 AGPL-3.0 License - https://ultralytics.com/license
// FoodLens variant. Native camera + LiteRT / ONNX, original Showcase layout and controls.
import 'dart:async';

import 'package:cupertino_ui/cupertino_ui.dart'
    show CupertinoIcons, CupertinoColors, CupertinoButton;
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:ultralytics_yolo/models/yolo_task.dart';

import 'camera_toolbar.dart';
import 'food_settings.dart';
import 'lens_picker.dart';
import 'performance_label.dart';
import 'threshold_slider_row.dart';
import 'zoom_indicator.dart';

class YOLOShowcase extends StatefulWidget {
  const YOLOShowcase({super.key});
  @override
  State<YOLOShowcase> createState() => _YOLOShowcaseState();
}

const _native = MethodChannel('foodlens');
void _send(String command, [int? value]) =>
    unawaited(_native.invokeMethod<void>(command, value));

class _YOLOShowcaseState extends State<YOLOShowcase> {
  final metrics = ValueNotifier((
    fps: 0.0,
    ms: 0.0,
    pre: 0.0,
    infer: 0.0,
    post: 0.0,
  ));
  final zoom = ValueNotifier(1.0);
  final lensLabel = ValueNotifier('');
  Map<Object?, Object?> data = {};
  @override
  void initState() {
    super.initState();
    _native.setMethodCallHandler((call) async {
      if (!mounted || call.method != 'frame') return;
      final d = Map<Object?, Object?>.of(call.arguments as Map);
      metrics.value = (
        fps: (d['fps'] as num).toDouble(),
        ms: (d['ms'] as num).toDouble(),
        pre: d['pre'] as double? ?? 0.0,
        infer: d['inference'] as double? ?? 0.0,
        post: d['post'] as double? ?? 0.0,
      );
      zoom.value = (d['zoom'] as int) / 100;
      lensLabel.value = 'Ø ${d['diameter']} см';
      setState(() => data = d);
    });
    _send('sync');
  }

  @override
  void dispose() {
    _native.setMethodCallHandler(null);
    metrics.dispose();
    zoom.dispose();
    lensLabel.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final frozen = data['frozen'] == true;
    final live = data['live'] == true;
    final personal = data['personal'] == true;
    return ColoredBox(
      color: const Color(0xff101114),
      child: Stack(
        fit: StackFit.expand,
        children: [
          const AndroidView(viewType: 'foodlens/sensor'),
          const IgnorePointer(
            child: DecoratedBox(
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topCenter,
                  end: Alignment.bottomCenter,
                  colors: [
                    Color(0xCF000000),
                    Color(0x16000000),
                    Color(0x00000000),
                    Color(0x00000000),
                    Color(0xAF000000),
                    Color(0xDD000000),
                  ],
                  stops: [0, .21, .33, .62, .81, 1],
                ),
              ),
            ),
          ),
          if (!live && !frozen)
            Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(
                    CupertinoIcons.viewfinder,
                    size: 68,
                    color: Colors.white70,
                  ),
                  const SizedBox(height: 18),
                  if (data['ready'] != true || data['loading'] == true)
                    const CircularProgressIndicator.adaptive()
                  else
                    CupertinoButton(
                      onPressed: () => _send('play'),
                      child: const Text(
                        'Включить камеру',
                        style: TextStyle(color: Colors.white, fontSize: 19),
                      ),
                    ),
                ],
              ),
            ),
          _ShowcaseOverlay(
            food: data,
            modelName:
                "${data['trayActive'] == true ? 'YOLO + UNIMIB' : 'YOLOv8n'} · ${data['device'] ?? '…'}",
            metrics: metrics,
            task: YOLOTask.segment,
            customModel: personal,
            modelErrorMessage: null,
            confidence: (data['threshold'] as int? ?? 39) / 100,
            iou: (data['iou'] as int? ?? 50) / 100,
            zoom: zoom,
            lensLabel: lensLabel,
            lenses: const [
              LensInfo(zoomFactor: 1, label: '1×'),
              LensInfo(zoomFactor: 2, label: '2×'),
              LensInfo(zoomFactor: 3, label: '3×'),
            ],
            isPaused: !live,
            versionLabel: 'FoodLens 0.10.0',
            onConfidenceChanged: (v) =>
                _send('threshold', (100 * v).round().clamp(10, 95)),
            onIouChanged: (v) => _send('iou', (100 * v).round().clamp(10, 90)),
            onLensSelected: (l) => _send('zoom', (l.zoomFactor * 100).round()),
            onPlayPause: () => _send('play'),
            onSwitchCamera: () => _send('photo'),
            isTorchOn: data['torch'] == true,
            showTorchControl: live,
            onToggleTorch: () => _send('torch'),
            onShare: () => _send('diary'),
            onInfo: () => _send('help'),
            onModels: () => showFoodSettings(context, data, _send),
            onImportModel: () => _send('library'),
            scanningQRCode: false,
          ),
        ],
      ),
    );
  }
}

class _ShowcaseOverlay extends StatelessWidget {
  final Map<Object?, Object?> food;
  const _ShowcaseOverlay({
    required this.food,
    required this.modelName,
    required this.metrics,
    required this.task,
    required this.customModel,
    required this.modelErrorMessage,
    required this.confidence,
    required this.iou,
    required this.zoom,
    required this.lensLabel,
    required this.lenses,
    required this.isPaused,
    required this.versionLabel,
    required this.onConfidenceChanged,
    required this.onIouChanged,
    required this.onLensSelected,
    required this.onPlayPause,
    required this.onSwitchCamera,
    required this.isTorchOn,
    required this.showTorchControl,
    required this.onToggleTorch,
    required this.onShare,
    required this.onInfo,
    required this.onModels,
    required this.onImportModel,
    required this.scanningQRCode,
  });

  final String modelName;
  final ValueListenable<
    ({double fps, double ms, double pre, double infer, double post})
  >
  metrics;
  final YOLOTask task;
  final bool customModel;
  final String? modelErrorMessage;
  final double confidence;
  final double iou;
  final ValueListenable<double> zoom;
  final ValueListenable<String> lensLabel;
  final List<LensInfo> lenses;
  final bool isPaused;
  final String? versionLabel;
  final ValueChanged<double> onConfidenceChanged;
  final ValueChanged<double> onIouChanged;
  final ValueChanged<LensInfo> onLensSelected;
  final VoidCallback onPlayPause;
  final VoidCallback onSwitchCamera;
  final bool isTorchOn;
  final bool showTorchControl;
  final VoidCallback onToggleTorch;
  final VoidCallback onShare;
  final VoidCallback onInfo;
  final VoidCallback? onModels;
  final VoidCallback? onImportModel;
  final bool scanningQRCode;

  // iOS YOLOView ports — kept as constants so the layout reads like the Swift source.
  static const double _sidePadding = 20;
  static const double _sliderRowGap = 2;

  @override
  Widget build(BuildContext context) {
    final insets = MediaQuery.paddingOf(context);
    final bottomSafe = defaultTargetPlatform == TargetPlatform.android;
    return SafeArea(
      left: false,
      right: false,
      bottom: bottomSafe,
      child: LayoutBuilder(
        builder: (context, constraints) {
          final landscape = constraints.maxWidth > constraints.maxHeight;
          final sliderWidth = landscape
              ? (constraints.maxWidth * 0.28).clamp(220.0, 300.0)
              : (constraints.maxWidth - 2 * _sidePadding) * 0.46;
          return Stack(
            fit: StackFit.expand,
            clipBehavior: Clip.none,
            children: [
              Positioned(
                left: 0,
                right: 0,
                bottom: CameraToolbar.height,
                child: _bottomControls(sliderWidth),
              ),
              if (landscape)
                Align(
                  alignment: Alignment.topCenter,
                  child: Transform.translate(
                    offset: Offset(0, -insets.top),
                    child: Padding(
                      padding: const EdgeInsets.only(top: 6),
                      child: SizedBox(
                        width: (constraints.maxWidth * 0.62).clamp(
                          360.0,
                          620.0,
                        ),
                        child: _topControls(context),
                      ),
                    ),
                  ),
                )
              else
                Positioned(
                  left: _sidePadding,
                  right: _sidePadding,
                  top: 8,
                  child: _topControls(context),
                ),
              Positioned(left: 0, right: 0, bottom: 0, child: _toolbar()),
            ],
          );
        },
      ),
    );
  }

  Widget _nutrition() {
    final has = (food['count'] as int? ?? 0) > 0;
    final kcal = has ? food['kcal'] : null;
    final found = food['found'] == true;
    final w = has ? food['weight'] : '—';
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: () => _send('details'),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                CupertinoIcons.circle_fill,
                color: found ? const Color(0xff60efb6) : Colors.white54,
                size: 7,
              ),
              const SizedBox(width: 5),
              Text(
                found
                    ? "Тарелка №${food['plateIndex']}"
                    : food['live'] == true && food['auto'] == true
                    ? 'Поиск'
                    : 'Вручную',
                style: const TextStyle(color: Colors.white70, fontSize: 13),
              ),
              const SizedBox(width: 7),
              Text(
                '$w г',
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ],
          ),
          const SizedBox(height: 5),
          FittedBox(
            fit: BoxFit.scaleDown,
            child: Text.rich(
              TextSpan(
                children: [
                  TextSpan(
                    text: kcal != null ? '≈ $kcal' : '—',
                    style: const TextStyle(
                      fontSize: 32,
                      fontWeight: FontWeight.w500,
                      letterSpacing: -1,
                    ),
                  ),
                  const TextSpan(
                    text: ' ккал',
                    style: TextStyle(fontSize: 16, fontWeight: FontWeight.w400),
                  ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 4),
          FittedBox(
            fit: BoxFit.scaleDown,
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                for (int i = 1; i <= 3; i++)
                  Padding(
                    padding: EdgeInsets.only(left: i == 1 ? 0 : 10),
                    child: Text.rich(
                      TextSpan(
                        children: [
                          TextSpan(
                            text: ['', 'Б ', 'Ж ', 'У '][i],
                            style: const TextStyle(color: Colors.white60),
                          ),
                          TextSpan(text: has ? food['m$i'].toString() : '—'),
                        ],
                      ),
                      style: const TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w500,
                      ),
                    ),
                  ),
                const Icon(
                  CupertinoIcons.chevron_right,
                  size: 12,
                  color: Colors.white54,
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _bottomControls(double sliderWidth) {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        // QR mode hides the sliders and the logo beside them.
        if (!scanningQRCode)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: _sidePadding),
            child: Row(
              children: [
                SizedBox(width: sliderWidth, child: _thresholdControls()),
                const SizedBox(width: 16),
                Expanded(
                  child: Align(
                    alignment: Alignment.centerRight,
                    child: _nutrition(),
                  ),
                ),
              ],
            ),
          ),
        Padding(
          padding: const EdgeInsets.fromLTRB(_sidePadding, 4, _sidePadding, 0),
          child: _infoRow(),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(_sidePadding, 2, _sidePadding, 2),
          child: food['frozen'] == true
              ? Row(
                  mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                  children: [
                    for (final e in {
                      if (food['scene'] == true)
                        'details': 'Состав'
                      else
                        'overview': 'Весь кадр',
                      'photo': 'Разметка',
                      'diary':
                          food['connected'] != false &&
                              food['cloud'] == true &&
                              food['photos'] == true
                          ? 'В дневник + фото'
                          : 'В дневник',
                    }.entries)
                      CupertinoButton(
                        padding: EdgeInsets.zero,
                        onPressed: () => _send(e.key),
                        child: Text(
                          e.value,
                          style: const TextStyle(
                            fontSize: 15,
                            color: Colors.white,
                          ),
                        ),
                      ),
                  ],
                )
              : _lensPicker(),
        ),
      ],
    );
  }

  /// Version stamp on the zoom reading's baseline at the sliders' left edge; the zoom reading stays centered.
  Widget _infoRow() {
    const baseline = 14.0;
    return Stack(
      clipBehavior: Clip.none,
      children: [
        Align(
          alignment: Alignment.topCenter,
          child: Baseline(
            baseline: baseline,
            baselineType: TextBaseline.alphabetic,
            child: GestureDetector(
              onTap: () => _send("diameter"),
              behavior: HitTestBehavior.opaque,
              child: _zoomLabel(),
            ),
          ),
        ),
        Positioned(
          right: 0,
          top: 0,
          bottom: 0,
          child: GestureDetector(
            onTap: () => _send(food['frozen'] == true ? 'shots' : 'photo'),
            behavior: HitTestBehavior.opaque,
            child: Container(
              alignment: Alignment.center,
              padding: const EdgeInsets.symmetric(horizontal: 10),
              decoration: BoxDecoration(
                color: CupertinoColors.black.withValues(alpha: 0.48),
                borderRadius: BorderRadius.circular(14),
              ),
              child: Text(
                food['frozen'] == true ? 'Мои снимки' : 'Фото и демо',
                style: const TextStyle(
                  color: CupertinoColors.white,
                  fontSize: 13,
                ),
              ),
            ),
          ),
        ),
        // Left edge matches the slider tracks and captions, which CupertinoSlider insets 8 px.
        if ((food['plates'] as int? ?? 0) > 1)
          Positioned(
            left: 0,
            top: 0,
            bottom: 0,
            child: GestureDetector(
              onTap: () => _send('nextPlate'),
              child: Container(
                alignment: Alignment.center,
                decoration: BoxDecoration(
                  color: const Color(0xff61f3bb),
                  borderRadius: BorderRadius.circular(14),
                ),
                padding: const EdgeInsets.symmetric(horizontal: 10),
                child: Text(
                  "№ ${food['plateIndex']} из ${food['plates']}${(food['remaining'] as int) > 1 ? '  ›' : ''}",
                  style: const TextStyle(
                    color: Color(0xff102f28),
                    fontWeight: FontWeight.w600,
                    fontSize: 14,
                  ),
                ),
              ),
            ),
          )
        else if (versionLabel != null)
          Positioned(
            left: 8,
            top: 0,
            child: Baseline(
              baseline: baseline,
              baselineType: TextBaseline.alphabetic,
              child: _version(),
            ),
          ),
      ],
    );
  }

  Widget _detectedFoods(BuildContext context) {
    if (food['loading'] == true ||
        (food['live'] != true && food['frozen'] != true)) {
      return const SizedBox.shrink();
    }
    final products = (food['products'] as List? ?? const []).cast<Map>();
    final waiting = food['checking'] == true;
    final held = food['held'] == true;
    final paused = food['frozen'] == true;
    final title = held
        ? 'Последний кадр'
        : products.isEmpty
        ? waiting
              ? 'Проверяю состав…'
              : 'Еда не распознана'
        : food['scene'] == true
        ? 'В кадре · ${products.length}'
        : (food['plates'] as int? ?? 0) > 1
        ? "Тарелка №${food['plateIndex']} · ${products.length}"
        : 'В порции · ${products.length}';
    final maxRows = MediaQuery.sizeOf(context).height < 740 ? 2 : 3;
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: () => _send(food['scene'] == true ? 'scene' : 'details'),
      child: Container(
        margin: const EdgeInsets.only(top: 7),
        padding: const EdgeInsets.symmetric(horizontal: 13, vertical: 8),
        decoration: BoxDecoration(
          color: const Color(0xe01b1b1e),
          borderRadius: BorderRadius.circular(16),
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: held ? const Color(0xffffd477) : Colors.white70,
                      fontWeight: FontWeight.w500,
                      fontSize: 13,
                    ),
                  ),
                ),
                Text(
                  products.isEmpty
                      ? 'Добавить'
                      : products.length > maxRows
                      ? 'Все (${products.length})'
                      : food['scene'] == true
                      ? 'Список'
                      : paused
                      ? 'Изменить'
                      : 'Проверить',
                  style: const TextStyle(
                    color: Color(0xff82caff),
                    fontWeight: FontWeight.w500,
                    fontSize: 13,
                  ),
                ),
                const Icon(
                  CupertinoIcons.chevron_right,
                  size: 14,
                  color: Color(0xff82caff),
                ),
              ],
            ),
            for (final item in products.take(maxRows))
              Padding(
                padding: const EdgeInsets.only(top: 5),
                child: Row(
                  children: [
                    Icon(
                      CupertinoIcons.circle_fill,
                      size: 9,
                      color: Color(item['color'] as int),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        item['name'] as String,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 16,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                    if (item['label'] != null)
                      Text(
                        item['label'] as String,
                        style: const TextStyle(
                          color: Colors.white70,
                          fontSize: 13,
                        ),
                      ),
                    const SizedBox(width: 12),
                    if (item['grams'] != null)
                      Text(
                        '${item['grams']} г',
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 15,
                          fontWeight: FontWeight.w500,
                        ),
                      ),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _topControls(BuildContext context) {
    return Column(
      children: [
        ValueListenableBuilder<
          ({double fps, double ms, double pre, double infer, double post})
        >(
          valueListenable: metrics,
          // QR scanning blanks the timing lines in place (zero metrics) so nothing below them moves.
          builder: (context, m, _) => PerformanceLabel(
            modelName: modelName,
            caption:
                'FOODLENS · ${task.label.toUpperCase()}${customModel ? ' · МОЯ' : ''}',
            onModels: onModels,
            fps: scanningQRCode ? 0 : m.fps,
            inferenceMs: m.ms,
            preMs: scanningQRCode ? 0 : m.pre,
            modelMs: scanningQRCode ? 0 : m.infer,
            postMs: scanningQRCode ? 0 : m.post,
          ),
        ),
        if (food["names"] != false) _detectedFoods(context),
        if (modelErrorMessage != null)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: DecoratedBox(
              decoration: BoxDecoration(
                color: Colors.black.withValues(alpha: 0.72),
                borderRadius: BorderRadius.circular(8),
                border: Border.all(color: Colors.white.withValues(alpha: 0.18)),
              ),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 10,
                  vertical: 8,
                ),
                child: Text(
                  modelErrorMessage!,
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 14,
                    fontWeight: FontWeight.w500,
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }

  Widget _thresholdControls() {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        ThresholdSliderRow(
          label: 'Confidence',
          value: confidence,
          min: 0.1,
          max: 0.95,
          onChanged: onConfidenceChanged,
        ),
        const SizedBox(height: _sliderRowGap),
        ThresholdSliderRow(
          label: 'IoU',
          value: iou,
          min: 0.1,
          max: 0.9,
          onChanged: onIouChanged,
        ),
      ],
    );
  }

  Widget _zoomLabel() {
    return ValueListenableBuilder<double>(
      valueListenable: zoom,
      builder: (context, z, _) => ValueListenableBuilder<String>(
        valueListenable: lensLabel,
        builder: (context, label, _) =>
            ZoomIndicator(currentZoom: z, lensLabel: label),
      ),
    );
  }

  Widget _lensPicker() {
    return ValueListenableBuilder<double>(
      valueListenable: zoom,
      builder: (context, z, _) => LensPicker(
        lenses: lenses,
        currentZoomFactor: z,
        onLensSelected: onLensSelected,
        trailing: showTorchControl ? _torchControl() : null,
      ),
    );
  }

  /// Torch chip plus its "Torch on" note to the right. The note's space is reserved (shown/hidden in place) so
  /// toggling the torch never shifts the chip or the centered zoom options.
  Widget _torchControl() {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        _torchChip(),
        const SizedBox(width: 6),
        Visibility(
          visible: isTorchOn,
          maintainSize: true,
          maintainAnimation: true,
          maintainState: true,
          child: const Text(
            'Torch on',
            style: TextStyle(
              color: CupertinoColors.systemYellow,
              fontSize: 11,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ],
    );
  }

  /// Torch toggle styled as a chip the same size as the lens (zoom) chips, sitting directly next to them. Uses the
  /// native lightning glyph (Cupertino has no flashlight icon).
  Widget _torchChip() {
    return Semantics(
      button: true,
      label: isTorchOn ? 'Turn torch off' : 'Turn torch on',
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: onToggleTorch,
        child: Container(
          decoration: BoxDecoration(
            color: Colors.black.withValues(alpha: 0.38),
            borderRadius: BorderRadius.circular(8),
          ),
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          child: Icon(
            isTorchOn
                ? CupertinoIcons.bolt_fill
                : CupertinoIcons.bolt_slash_fill,
            color: isTorchOn ? CupertinoColors.systemYellow : Colors.white,
            size: 17,
          ),
        ),
      ),
    );
  }

  Widget _version() {
    return Text(
      versionLabel!,
      style: TextStyle(
        color: Colors.white.withValues(alpha: 0.6),
        fontSize: 12,
      ),
    );
  }

  Widget _toolbar() {
    return CameraToolbar(
      onVideo: () => _send('video'),
      recording: food['video'] as String?,
      microphone: food['mic'] == true,
      onCapture: () => _send('capture'),
      captured: food["captured"] == true,
      isPaused: isPaused,
      frozen: food["frozen"] == true,
      onPlayPause: onPlayPause,
      onSwitchCamera: onSwitchCamera,
      onShare: onShare,
      onInfo: onInfo,
      onScanQR: onImportModel,
      isScanningQR: scanningQRCode,
    );
  }
}
