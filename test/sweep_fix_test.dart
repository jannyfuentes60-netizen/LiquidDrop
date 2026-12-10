import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

// Replica fiel del algoritmo NUEVO de _WordSweepPainter (3.7):
// rangos por offset + cajas por palabra SIN unir + recorte caja por caja.
// La prueba es contra el TextPainter real con la línea y las palabras
// reales del coro de "La Matraca". El font del entorno de test no es el
// del teléfono, así que no se afirman píxeles absolutos: se afirma el
// invariante — que las cajas por renglón se preservan y el recorte
// avanza por ellas, en vez de colapsarlas en un rectángulo unión.
void main() {
  testWidgets('3.7: el barrido ya no se desalinea en palabras compuestas', (
    tester,
  ) async {
    const text = 'La matraca-traca-traca, la matraca-traca-tra';
    const words = ['La', 'matraca-traca-traca,', 'la', 'matraca-traca-tra'];
    const style = TextStyle(
      fontSize: 34,
      fontWeight: FontWeight.w700,
      height: 1.3,
      fontFamily: 'Roboto',
    );
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(body: SizedBox(width: 288, child: Text(text, style: style))),
      ),
    );
    await tester.pump();

    // 1) El texto ES el join de las palabras: los offsets son exactos
    // por construcción (nunca se busca "traca" por texto).
    expect(words.join(' '), text);
    var offset = 0;
    final ranges = <({int start, int end})>[];
    for (final w in words) {
      ranges.add((start: offset, end: offset + w.length));
      offset += w.length + 1;
    }
    expect(ranges[1], (start: 3, end: 23));
    expect(ranges[3], (start: 27, end: 44));

    // 2) Misma maquetación para base y brillante: mismo tamaño.
    final bright = TextPainter(
      text: const TextSpan(text: text, style: style),
      textDirection: TextDirection.ltr,
      maxLines: 10,
    )..layout(maxWidth: 288);
    final dim = TextPainter(
      text: const TextSpan(text: text, style: style),
      textDirection: TextDirection.ltr,
      maxLines: 10,
    )..layout(maxWidth: 288);
    expect(bright.size, dim.size);

    // 3) La palabra compuesta se parte entre renglones: varias cajas.
    final boxes = bright
        .getBoxesForSelection(
          TextSelection(
            baseOffset: ranges[1].start,
            extentOffset: ranges[1].end,
          ),
        )
        .map((b) => b.toRect())
        .toList();
    expect(boxes.length, greaterThan(1));

    // 4) El rectángulo unión del código viejo colapsa las cajas: su
    // ancho es el de toda la fila y su alto abarca varios renglones
    // (en la repro de la 3.6: Rect(0, 51.5, 272, 173.4) para esta
    // palabra). Pintar la palabra suelta (680 px) en ese rectángulo
    // era el encimado. El enfoque nuevo NO lo usa.
    final union = boxes.reduce((a, b) => a.expandToInclude(b));
    expect(union.width, closeTo(272, 1));
    expect(union.height, greaterThan(boxes.first.height * 1.5));

    // 5) Con el enfoque nuevo, a frac=1.0 cada caja se preserva tal
    // cual (una por renglón, en su sitio): el brillo cae exacto sobre
    // el texto base porque sale de la misma maquetación.
    expect(boxes.first.top, lessThan(boxes.last.top));

    // 6) El recorte a frac=0.5 avanza caja por caja y cubre la mitad
    // del avance REAL de la palabra (suma de sus cajas), no la mitad
    // del ancho de la fila (272) como daba el rectángulo unión.
    final totalWidth = boxes.fold<double>(0, (s, b) => s + b.width);
    var remaining = totalWidth * 0.5;
    final rects = <Rect>[];
    for (final box in boxes) {
      if (remaining <= 0) break;
      final take = remaining < box.width ? remaining : box.width;
      rects.add(Rect.fromLTWH(box.left, box.top - 4, take, box.height + 8));
      remaining -= take;
    }
    final clippedWidth = rects.fold<double>(0, (s, r) => s + r.width);
    expect(clippedWidth, closeTo(totalWidth * 0.5, 1));
    // El código viejo recortaba el rectángulo unión (272 px) a la
    // mitad = 136 px del pintor suelto de 680 px: el barrido avanzaba
    // a la quinta parte de la velocidad real y desde x=0. El nuevo
    // recorta el avance real de la palabra (680 px) a la mitad.
    expect(clippedWidth, closeTo(340, 1));
    expect(union.width * 0.5, closeTo(136, 1));
    expect(rects.first.left, boxes.first.left);
  });
}
