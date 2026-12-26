[![build-release](https://github.com/openhtmltopdf/openhtmltopdf/workflows/release/badge.svg)](https://github.com/openhtmltopdf/openhtmltopdf/actions?query=workflow%3Arelease)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.openhtmltopdf/openhtmltopdf-pdfbox)](https://central.sonatype.com/artifact/io.github.openhtmltopdf/openhtmltopdf-pdfbox)

# Open HTML to PDF

**HTML and CSS in, PDF out.** Open HTML to PDF is a pure-Java library that lays out HTML with CSS and writes PDF
files or images. It runs inside your JVM, from Java 8 on. There is no browser to install and no external process
to start.

[![An invoice, an annual report and a bilingual leaflet rendered by Open HTML to PDF](docs/showcase/showcase.png)](#examples)

These pages are output of the library. Their HTML and CSS is in this repository: see the [examples](#examples).

+ **Made for pages.** Page sizes and margins, headers and footers with page numbers, footnotes, table heads that
  repeat on every page, totals carried over from page to page, and control over page breaks.
+ **The CSS you know.** Flexbox, custom properties, `calc()`, gradients, shadows, opacity, transforms, multi-column
  text, `:is()` and `:has()`, cascade layers.
+ **Accessible and archival PDFs.** Tagged PDF for screen readers (PDF/UA), and PDF/A.
+ **Vector output.** Text stays text that can be selected and searched. SVG stays vector art, also as a CSS
  background image.
+ **Left to right and right to left.** Right-to-left text such as Arabic, with its tables and lists, through an
  optional module.

## Examples

Each example is one HTML file with its CSS in a `<style>` element.
[`ShowcaseRunner`](openhtmltopdf-examples/src/main/java/com/openhtmltopdf/showcase/ShowcaseRunner.java) renders all
of them. The pictures below are the resulting PDF pages, only scaled down and put on a grey background.

### Invoice with carried-over totals

[![The end of the first page of an invoice with "Carried forward", and the start of the second page with "Brought forward"](docs/showcase/invoice-carry.png)](docs/showcase/invoice-carry.png)

The end of page 1 and the start of page 2. The table breaks where the page ends, and the column head repeats on
every page. "Carried forward" and "Brought forward" show the sum of the rows so far. The first page has no "Brought
forward" and the last page no "Carried forward".

Your code does no arithmetic per page, and does not need to know where the pages break. Each row brings its running
sum in a data attribute, and CSS picks the one that applies to the page:

```html
<tr data-sum="1,697.60"><td>Paper cups 8 oz</td>  <td>20</td><td>6.40</td><td>128.00</td></tr>
<tr data-sum="1,811.20"><td>Paper cups 12 oz</td> <td>16</td><td>7.10</td><td>113.60</td></tr>
```

```css
table.items { -fs-table-paginate: paginate; }

/* The head shows the sum the page starts with, the foot the sum of its last row. */
.items thead tr.brought td:last-child::after { content: -fs-running-attr(data-sum, start); }
.items tfoot.carry td:last-child::after { content: -fs-running-attr(data-sum, last); }

/* No "Brought forward" on the first page, no "Carried forward" on the last. */
.items thead tr.brought:-fs-first-fragment { display: none; }
.items tfoot.carry:-fs-last-fragment { display: none; }
```

[![The three pages of the invoice](docs/showcase/invoice.png)](docs/showcase/invoice.png)

Net amount, tax and total are rows of the same table, in a `tbody` that is not broken across pages. So the carry
still holds when they move to the next page. More about this in the wiki:
[carry-over values](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Paginated-table-carry-over-and-fragments).

Also uses flexbox, custom properties, `:is()`, `color-mix()`, a `box-shadow` with blur, an inline SVG logo, a QR
code and "Page 1 of 3" in the page margin.
Source: [invoice.html](openhtmltopdf-examples/src/main/resources/showcase/invoice.html)

### Annual report

[![Two pages of an annual report](docs/showcase/report.png)](docs/showcase/report.png)

The bar chart is plain HTML: each bar gets its height from `calc()` and a custom property. The ring chart is inline
SVG. The text runs in two columns, and its footnotes sit at the bottom of the page.

Uses flexbox, linear and radial gradients, `opacity`, `box-shadow` with blur, `calc()` with `var()`, `:has()`,
`color-mix()`, `column-count`, `float: footnote` and inline SVG.
Source: [report.html](openhtmltopdf-examples/src/main/resources/showcase/report.html)

### Ticket

[![A cinema ticket with a QR code](docs/showcase/ticket.png)](docs/showcase/ticket.png)

A page of its own size. The stars are an SVG file used as a background image over a gradient, and they stay vector
art in the PDF.

Uses `@page` with a custom size and background, an SVG `background-image` sized with `background-size`,
linear, radial and repeating gradients, `text-shadow`, `rotate` and a QR code.
Source: [ticket.html](openhtmltopdf-examples/src/main/resources/showcase/ticket.html),
[stars.svg](openhtmltopdf-examples/src/main/resources/showcase/stars.svg)

### Bilingual leaflet, tagged for screen readers

<a href="docs/showcase/leaflet.png"><img src="docs/showcase/leaflet.png" width="460" alt="A library leaflet in English and Arabic"></a>

English and Arabic side by side. In the Arabic half the text, the list markers and the table columns run from right
to left, and the bar of the note is on the right: it is set with a logical property. The PDF is tagged (PDF/UA), so
a screen reader gets headings, lists and tables. It passes the PDF/UA-1 checks of [veraPDF](https://verapdf.org/).

Uses `usePdfUaAccessibility(true)`, `dir="rtl"` with the right-to-left module, flexbox, logical properties and a
linear gradient.
Source: [leaflet.html](openhtmltopdf-examples/src/main/resources/showcase/leaflet.html)

<details>
<summary>The start of its tag tree, as <code>pdfinfo -struct-text</code> prints it</summary>

```
H2 (block)
  "Join in three steps"
L (block):
   /ListNumbering /Decimal
  LI (block)
    Lbl (block)
      "1.  "
    LBody (block)
      "Bring a photo ID."
  ...
H2 (block)
  "Opening hours"
Table (block)
  THead
    TR
      TH:
         /Scope /Column
        "Day"
      TH:
         /Scope /Column
        "Hours"
  TBody
    TR
      TD
        "Monday to Friday"
      TD
        "9:00 to 19:00"
    ...
```

</details>

### Render the examples yourself

```
./mvnw -q -DskipTests install
./mvnw -q -pl openhtmltopdf-examples exec:java@showcase
```

The PDF files are written to `target/showcase`.

## Quick start

Add the PDF renderer and, to parse real-world HTML, [jsoup](https://jsoup.org/)
(use the latest version shown on [Maven Central](https://central.sonatype.com/artifact/io.github.openhtmltopdf/openhtmltopdf-pdfbox)):

```xml
<dependency>
  <groupId>io.github.openhtmltopdf</groupId>
  <artifactId>openhtmltopdf-pdfbox</artifactId>
  <version>${openhtmltopdf.version}</version>
</dependency>
<dependency>
  <groupId>org.jsoup</groupId>
  <artifactId>jsoup</artifactId>
  <version>${jsoup.version}</version>
</dependency>
```

Convert an HTML file to a PDF file:

```java
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import org.jsoup.Jsoup;
import org.jsoup.helper.W3CDom;

import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;

public class HtmlToPdf {
    public static void main(String[] args) throws Exception {
        File input = new File(args[0]);
        File output = new File(args[1]);

        // Parse real-world HTML with jsoup, then hand the W3C DOM to the renderer.
        org.w3c.dom.Document doc = W3CDom.convert(Jsoup.parse(input, "UTF-8"));

        try (OutputStream os = new FileOutputStream(output)) {
            PdfRendererBuilder builder = new PdfRendererBuilder();
            // The base URI resolves relative links to images, CSS and fonts.
            builder.withW3cDocument(doc, input.toURI().toString());
            // Optional: only load resources from the input's directory.
            String base = input.getParentFile().toURI().toString();
            builder.useExternalResourceAccessControl(
                    (uri, type) -> uri.startsWith(base),
                    ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
            builder.toStream(os);
            builder.run();
        }
    }
}
```

Useful builder options:

+ `useFont(new File("fonts/MyFont.ttf"), "MyFont")` makes a TrueType font available to CSS as
  `font-family: 'MyFont'`. Without it only the 14 standard PDF fonts are available, which cover Latin text only.
+ `useExternalResourceAccessControl(...)` decides which resources (images, CSS, fonts, file embeds) may be loaded.
  By default everything is allowed except file embeds (`<a download>`).
+ `usePdfUaAccessibility(true)` and `usePdfAConformance(...)` produce accessible (PDF/UA) or archival (PDF/A) documents.
  Both need fonts registered with `useFont`, as the standard fonts are then disabled.
+ `useSVGDrawer(new BatikSVGDrawer())` (module `openhtmltopdf-svg-support`) renders SVG images.
+ `useRenderLimits(...)` caps the pages, resources and layout work of one render. Lower the
  [limits](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Render-limits) for documents you do not control.

JPEG, PNG, GIF and BMP images work out of the box, TIFF images from Java 9 on.
An image in another format is embedded too when an ImageIO plugin on the classpath can read it,
for example WebP with `com.twelvemonkeys.imageio:imageio-webp`.

A document that is well-formed XML needs no jsoup: pass it with `withUri(...)`, `withFile(...)` or
`withHtmlContent(...)`.

## Features

+ PDF output with [Apache PDFBox](https://pdfbox.apache.org/), image output with Java2D.
+ Tagged, accessible PDFs (PDF/UA) and archival PDFs (PDF/A).
+ Paged media: page margin boxes, running elements, footnotes, repeated table headers and footers, control over page
  breaks, and extra pages for content that is cut off at the page edge.
+ Flexbox, CSS transforms, custom properties and `calc()`, cascade layers, gradients and shadows.
+ SVG and MathML through optional modules.
+ Font fallback, ligatures and optional kerning.
+ Right-to-left and bidirectional text, with some limits, through an optional module.
+ Limits on the work one render may do, for documents from sources you do not trust.
+ Visual regression tests that compare the rendered PDFs.

Not supported: CSS grid, JavaScript, and OpenType fonts with CFF outlines (usually `.otf` files).

### Modules

All modules have the group id `io.github.openhtmltopdf` and the same version.

| Module | What it adds |
|---|---|
| `openhtmltopdf-pdfbox` | PDF output. It brings in `openhtmltopdf-core`, the layout engine. |
| `openhtmltopdf-java2d` | Image output. |
| `openhtmltopdf-svg-support` | SVG, with Apache Batik. |
| `openhtmltopdf-mathml-support` | MathML. |
| `openhtmltopdf-latex-support` | LaTeX, converted with SnuggleTeX. Formulas need the MathML module too. |
| `openhtmltopdf-rtl-support` | Right-to-left and bidirectional text, with ICU4J. |
| `openhtmltopdf-objects` | QR codes and other barcodes with ZXing, and simple charts with JFreeChart, through the `<object>` element. |
| `openhtmltopdf-slf4j` | Logging to SLF4J. |

## What it is not

Open HTML to PDF uses its own engine to render HTML and CSS, not a browser engine such as WebKit or Blink. It
supports only a part of what browsers do, and it does not run JavaScript. Expect to adapt a web page before its PDF
output looks like it does in a browser. A document written for print, such as the examples above, is the better
starting point.

Flexbox is supported from version 1.4.0, with [some limits](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Flexbox).
CSS grid is not supported: a page that uses it must be changed to flexbox, HTML tables or floats.

The built-in parser reads well-formed XML and cannot interpret the full HTML specification. Parse real-world HTML
with [jsoup](https://jsoup.org/) first and pass the `Document` to the renderer, as in the [quick start](#quick-start).

## Documentation

+ [Documentation wiki](https://github.com/openhtmltopdf/openhtmltopdf/wiki), with among others:
  + [Integration guide](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Integration-Guide)
  + [Page features](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Page-features): page sizes, margin boxes,
    page counters, running elements
  + [CSS reference](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Big-CSS-reference) and
    [Flexbox](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Flexbox)
  + [Fonts](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Fonts)
  + [Accessible PDFs (PDF/UA)](https://github.com/openhtmltopdf/openhtmltopdf/wiki/PDF-Accessibility-(PDF-UA,-WCAG,-Section-508)-Support)
    and [PDF/A](https://github.com/openhtmltopdf/openhtmltopdf/wiki/PDF-A-Standards-Compliance)
  + [Render limits](https://github.com/openhtmltopdf/openhtmltopdf/wiki/Render-limits)
+ [Artifacts on Maven Central](https://central.sonatype.com/namespace/io.github.openhtmltopdf)
+ [Releases](https://github.com/openhtmltopdf/openhtmltopdf/releases)
+ Questions go to the [discussions](https://github.com/openhtmltopdf/openhtmltopdf/discussions), bugs to the
  [issues](https://github.com/openhtmltopdf/openhtmltopdf/issues). For security issues see the
  [security policy](SECURITY.md).

This project continues the [original OpenHTMLtoPDF project](https://github.com/danfickle/openhtmltopdf). The
following were made for the original project and are no longer updated. They use its old Maven group id
`com.openhtmltopdf` and show none of the newer features:

+ [Online sandbox](https://sandbox.openhtmltopdf.com/), running version 1.0.10 from 2021.
+ [Templates](https://danfickle.github.io/pdf-templates/index.html), MIT licensed, last updated in 2021.
+ [Showcase document (PDF)](https://openhtmltopdf.com/showcase.pdf)
+ [Sample project: Pretty Resume Generator](https://github.com/danfickle/pretty-resume)

## Releases

Every change merged to `main` is released to Maven Central. The
[releases page](https://github.com/openhtmltopdf/openhtmltopdf/releases) lists what each version changed. Many wiki
pages say from which version a feature is available.

[CHANGELOG.md](CHANGELOG.md) holds the history of the original project up to its version 1.0.10.

## FAQ

+ **Which Java versions?** At least Java 8. Each change is built and tested with Temurin 8, 11, 17, 21 and 25.
+ **Is it a web browser?** No. It does not run JavaScript, and it implements only a part of the web standards.
  CSS grid, for example, is missing.
+ **My HTML is not well-formed XML.** Parse it with jsoup first, see the [quick start](#quick-start).
+ **Characters are missing in the PDF.** The standard PDF fonts cover Latin text only. Register a font that has the
  characters with `useFont`, and name it in `font-family`.
+ **Does it run on Android?** No.
+ More in the [FAQ and tips](https://github.com/openhtmltopdf/openhtmltopdf/wiki/FAQ---Tips) of the wiki.

## Contributing

Bug reports, test cases and pull requests are welcome: see [CONTRIBUTING.md](CONTRIBUTING.md).

A rendering change usually comes with a visual regression test: an HTML file in
`openhtmltopdf-examples/src/main/resources/visualtest/html/`, the expected PDF in `visualtest/expected/`, and a test
method in
[`VisualRegressionTest`](openhtmltopdf-examples/src/test/java/com/openhtmltopdf/visualregressiontests/VisualRegressionTest.java).

## License

Open HTML to PDF is distributed under the LGPL. Open HTML to PDF itself is licensed
under the GNU Lesser General Public License, version 2.1 or later, available at
https://www.gnu.org/copyleft/lesser.html. You can use Open HTML to PDF in any
way and for any purpose you want as long as you respect the terms of the
license. A copy of the LGPL license is included as LICENSE-LGPL-2.1.txt or LICENSE-LGPL-3.txt
in our distributions and in our source tree.

An exception to this is the pdf-a testing module, which is licensed under the GPL. This module is not distributed to
Maven Central and is for testing only.

Open HTML to PDF uses a couple of FOSS packages to get the job done. A list
of these can be found in the [dependency graph](https://github.com/openhtmltopdf/openhtmltopdf/network/dependencies).

The fonts used by the examples (Karla, Source Sans Pro, Noto Naskh Arabic) are licensed under the SIL Open Font
License.

## Accreditation

Thanks to @danfickle for his work advancing the OpenHtmlToPdf project beyond FlyingSaucer.

Open HTML to PDF is based on [Flying-saucer](https://github.com/flyingsaucerproject/flyingsaucer). Credit goes to the
contributors of that project. Code will also be used
from [neoFlyingSaucer](https://github.com/danfickle/neoflyingsaucer)
