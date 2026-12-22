// Ultralytics 🚀 AGPL-3.0 License - https://ultralytics.com/license
import 'package:material_ui/material_ui.dart';
import 'package:ultralytics_yolo/widgets/yolo_showcase.dart';

class CameraInferenceScreen extends StatelessWidget {
  const CameraInferenceScreen({super.key});
  @override
  Widget build(BuildContext context) => const Scaffold(body:YOLOShowcase());
}
