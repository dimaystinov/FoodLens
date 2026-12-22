// Ultralytics 🚀 AGPL-3.0 License - https://ultralytics.com/license

import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart';

class CameraToolbar extends StatelessWidget {
  static const double height = 74;
  final VoidCallback? onCapture;
  final bool captured;
  final VoidCallback? onVideo;
  final String? recording;
  final bool microphone;
  static const double iconSize = 20;

  /// Inference paused state; controls the play/pause icon.
  final bool isPaused;
  final bool frozen;

  /// Fires when the user taps the play/pause button.
  final VoidCallback onPlayPause;

  /// Fires on the camera-flip button.
  final VoidCallback onSwitchCamera;

  /// Fires on the share button (capture + system share / save).
  final VoidCallback onShare;

  /// Fires on the info button.
  final VoidCallback onInfo;

  /// Starts QR scanning through the current camera stream, or cancels the active scan.
  final VoidCallback? onScanQR;

  /// Highlights the QR button while scanning; tapping it again cancels.
  final bool isScanningQR;

  const CameraToolbar({
    super.key,
    required this.isPaused,
    this.frozen = false,
    this.captured = false,
    this.onCapture,
    this.onVideo,
    this.recording,
    this.microphone = false,
    required this.onPlayPause,
    required this.onSwitchCamera,
    required this.onShare,
    required this.onInfo,
    this.onScanQR,
    this.isScanningQR = false,
  });

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      height: height,
      child: ColoredBox(
        color: Colors.black.withValues(alpha: 0.7),
        child: Row(
          children: [
            _ToolbarButton(
              // play.fill / pause.fill on iOS → matching Cupertino glyphs for the closest visual to SF Symbols.
              icon: isPaused
                  ? CupertinoIcons.play_fill
                  : CupertinoIcons.pause_fill,
              onPressed: onPlayPause,
              semanticLabel: isPaused ? 'Вернуться к камере' : 'Пауза',
            ),
            if (onVideo != null)
              Expanded(
                child: CupertinoButton(
                  padding: EdgeInsets.zero,
                  onPressed: onVideo,
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        recording == null
                            ? CupertinoIcons.video_camera_solid
                            : CupertinoIcons.stop_fill,
                        color: const Color(0xffff5149),
                        size: 25,
                        semanticLabel: recording == null
                            ? 'Записать видео'
                            : 'Остановить запись',
                      ),
                      Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          if (microphone)
                            const Icon(
                              CupertinoIcons.mic_fill,
                              size: 12,
                              color: Colors.white,
                            ),
                          Text(
                            recording ?? 'Видео',
                            style: const TextStyle(
                              fontSize: 12,
                              color: Colors.white,
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              )
            else
              _ToolbarButton(
                icon: frozen
                    ? CupertinoIcons.pencil_outline
                    : CupertinoIcons.photo,
                onPressed: onSwitchCamera,
                semanticLabel: frozen ? 'Разметка' : 'Выбрать фото',
              ),
            if (onCapture != null)
              Expanded(
                child: CupertinoButton(
                  padding: EdgeInsets.zero,
                  onPressed: onCapture,
                  child: Container(
                    width: 64,
                    height: 64,
                    padding: const EdgeInsets.all(4),
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      border: Border.all(color: Colors.white, width: 3),
                    ),
                    child: DecoratedBox(
                      decoration: BoxDecoration(
                        shape: BoxShape.circle,
                        color: captured
                            ? const Color(0xff61f3bb)
                            : Colors.white,
                      ),
                      child: Icon(
                        captured
                            ? CupertinoIcons.check_mark
                            : frozen
                            ? CupertinoIcons.arrow_down_to_line
                            : CupertinoIcons.camera_fill,
                        size: 25,
                        color: Colors.black,
                        semanticLabel: captured
                            ? 'Снимок сохранён. Открыть разметку'
                            : frozen
                            ? 'Сохранить снимок'
                            : 'Сфотографировать',
                      ),
                    ),
                  ),
                ),
              ),
            _ToolbarButton(
              icon: frozen
                  ? CupertinoIcons.check_mark_circled
                  : CupertinoIcons.book,
              onPressed: onShare,
              semanticLabel: frozen ? 'В дневник' : 'Дневник',
            ),
            if (onScanQR != null)
              _ToolbarButton(
                icon: CupertinoIcons.square_grid_2x2,
                onPressed: onScanQR!,
                semanticLabel: 'Мои данные',
                selected: isScanningQR,
              ),
            if (onCapture == null)
              _ToolbarButton(
                icon: CupertinoIcons.info,
                onPressed: onInfo,
                semanticLabel: 'Ultralytics',
              ),
          ],
        ),
      ),
    );
  }
}

class _ToolbarButton extends StatelessWidget {
  final IconData icon;
  final VoidCallback onPressed;
  final String semanticLabel;

  /// Toggle state for mode buttons such as QR scanning; null for plain actions.
  final bool? selected;

  const _ToolbarButton({
    required this.icon,
    required this.onPressed,
    required this.semanticLabel,
    this.selected,
  });

  static const _activeColor = Color(0xFFFFD60A);

  @override
  Widget build(BuildContext context) {
    final active = selected ?? false;
    return Expanded(
      child: Semantics(
        selected: selected,
        child: CupertinoButton(
          padding: EdgeInsets.zero,
          onPressed: onPressed,
          child: DecoratedBox(
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: active ? _activeColor.withValues(alpha: 0.16) : null,
            ),
            child: SizedBox.square(
              dimension: 44,
              child: Icon(
                icon,
                color: active ? _activeColor : Colors.white,
                size: CameraToolbar.iconSize,
                semanticLabel: semanticLabel,
              ),
            ),
          ),
        ),
      ),
    );
  }
}
