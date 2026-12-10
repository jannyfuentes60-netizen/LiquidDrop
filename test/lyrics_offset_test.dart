import 'package:flutter_test/flutter_test.dart';

import 'package:pocoyitube_music/core/models/media.dart';

// 3.9 (reversión de la 3.8, orden del usuario 2026-12-09: "ponla
// como la da el proveedor"): la letra sigue los tiempos del
// proveedor al pie de la letra, sin acomodos. El lado Dart no
// inventa tiempos de palabra ni aplica ningún offset: lo que llega
// del host en JSON se usa tal cual.
// - wordSync=false (YouTube Music, como Dr. Doctor): líneas con
//   solo tiempos de línea, SIN palabras — el barrido por palabra
//   no existe en esas rolas; la línea se ilumina entera.
// - wordSync=true (lrc.red, como La Matraca): las palabras llegan
//   con sus tiempos exactos del proveedor y se conservan tal cual.
void main() {
  test('3.9: línea sin tiempos por palabra se queda sin palabras', () {
    final line = LyricLine.fromJson(<String, dynamic>{
      'text': 'Yo soy el doctor',
      'startMs': 12340,
      'endMs': 15670,
      // Sin 'words': el proveedor no trae tiempos por palabra.
    });
    expect(line.text, 'Yo soy el doctor');
    expect(line.startMs, 12340);
    expect(line.endMs, 15670);
    expect(line.words, isEmpty);
  });

  test('3.9: línea con wordSync=true conserva las palabras exactas', () {
    final line = LyricLine.fromJson(<String, dynamic>{
      'text': 'La matraca traca traca',
      'startMs': 10000,
      'endMs': 12500,
      'words': <Map<String, dynamic>>[
        {'text': 'La', 'startMs': 10000, 'endMs': 10400},
        {'text': 'matraca', 'startMs': 10400, 'endMs': 11000},
        {'text': 'traca', 'startMs': 11000, 'endMs': 11700},
        {'text': 'traca', 'startMs': 11700, 'endMs': 12500},
      ],
    });
    expect(line.words.length, 4);
    expect(line.words[1].text, 'matraca');
    expect(line.words[1].startMs, 10400);
    expect(line.words[1].endMs, 11000);
    expect(line.words[3].startMs, 11700);
  });

  test('3.9: el resultado conserva fuente y tiempos de línea', () {
    final result = LyricsResult.fromJson(<String, dynamic>{
      'source': 'YouTube Music',
      'lines': <Map<String, dynamic>>[
        {'text': 'Primera', 'startMs': 0, 'endMs': 2000},
        {'text': 'Segunda', 'startMs': 2000, 'endMs': 4500},
      ],
    });
    expect(result.source, 'YouTube Music');
    expect(result.lines.length, 2);
    expect(result.lines[0].startMs, 0);
    expect(result.lines[1].startMs, 2000);
    expect(result.lines.every((l) => l.words.isEmpty), isTrue);
  });
}
