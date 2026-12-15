# Nexus fractal geometry catalogue

The 100 entries are formula families, not seed or scale variants. Each samples a bounded scalar field with finite iteration caps; the recurrence output is mapped to a solid/air threshold. 2D and map formulas receive a spatial 3D fold so they produce volumes. Entries named `*_SIEVE`, `*_FOAM`, `*_BULB`, and `*_ATTRACTOR` are voxel-field adaptations, not claims of exact escape-time membership or a mathematically exact attractor solid.

## Complex quadratic and polynomial escape (1-24)

Each Mandelbrot entry iterates `z -> P(z)+c`, starting at zero; Julia entries start at the coordinate and use a fixed `c`. Powers 3, 4, 5, 6, and 8 use `P(z)=z^p`. The named variants apply the following recurrence: Burning Ship takes `(|Re z|+i|Im z|)^2+c`; Celtic takes `|Re(z^2)+cRe|+i Im(z^2+c)`; Buffalo takes `|Re(z^2)+cRe|+i|Im(z^2+c)|`; Perpendicular uses `Re(z^2)+cRe + i(2|Re z| Im z+cIm)`; Tricorn conjugates `z` before squaring; Spider updates `c -> c+z` each step; Phoenix adds a weighted previous iterate; Nova quadratic uses a bounded Newton step for `z^2-1` plus parameter drift. Magnet Type I iterates `z -> ((z^2+c-1)/(2z+c-2))^2`, with a bounded denominator.

| Formula IDs |
| --- |
| `MANDELBROT_QUADRATIC`, `JULIA_QUADRATIC`, `BURNING_SHIP`, `CELTIC_MANDELBROT`, `BUFFALO_MANDELBROT`, `PERPENDICULAR_MANDELBROT`, `TRICORN`, `SPIDER`, `PHOENIX` |
| `MULTIBROT_CUBIC`, `MULTIBROT_QUARTIC`, `MULTIBROT_QUINTIC`, `MULTIBROT_SEXTIC`, `MULTIBROT_OCTIC`, `JULIA_CUBIC`, `JULIA_QUARTIC` |
| `JULIA_BURNING_SHIP`, `JULIA_CELTIC`, `JULIA_BUFFALO`, `JULIA_PERPENDICULAR`, `JULIA_TRICORN`, `JULIA_SPIDER`, `NOVA_QUADRATIC`, `MAGNET_TYPE_I` (Magnet Type I rational map, sourced from Ultrafractal Standard Magnet 1) |

## Newton and Halley basins (14)

The polynomial entries iterate Newton's map `z -> z-f(z)/f'(z)` and encode the converged root sector, iteration count, and residual. `HALLEY_*` use the second derivative in Halley's update. Sine, cosine, exponential, rational, cosine-shift, cubic-cosine, and drifted Nova entries substitute the named function or polynomial into the same bounded solver. Their solids visualize basin structure rather than representing an escape-time set.

`NEWTON_CUBIC`, `NEWTON_QUARTIC`, `NEWTON_QUINTIC`, `NEWTON_SEXTIC`, `NEWTON_OCTIC`, `NEWTON_SINE`, `NEWTON_COSINE`, `NEWTON_EXPONENTIAL`, `NEWTON_COSINE_SHIFT`, `NEWTON_RATIONAL`, `HALLEY_CUBIC`, `HALLEY_QUARTIC`, `NOVA_NEWTON`, `NEWTON_CUBIC_COS`.

## Three-dimensional escape and fold fields (22)

Mandelbulb entries use spherical-coordinate power maps; the Tricorn and Burning Ship forms add conjugate/angular and absolute-coordinate folds. Mandelbox entries use box and sphere folds, with tetrahedral, octahedral, cross, or rotation adaptations. Quaternion entries square a 4D quaternion and slice its scalar component. Menger and Sierpinski escape entries use their named coordinate folds. Kleinian and Apollonian entries use bounded spherical inversion iterations. Octahedral and tetrahedral bulbs add the corresponding symmetry folds. These are voxel-field constructions inspired by the named forms; the altered folds and finite thresholds are part of this implementation.

`MANDELBULB_POWER3`, `MANDELBULB_POWER5`, `MANDELBULB_POWER8`, `MANDELBULB_POWER11`, `MANDELBULB_TRICORN`, `MANDELBULB_BURNING_SHIP`, `MANDELBOX_CLASSIC`, `MANDELBOX_SPHERE_FOLD`, `MANDELBOX_TETRA_FOLD`, `MANDELBOX_OCTAHEDRAL`, `MANDELBOX_CROSS_FOLD`, `MANDELBOX_ROTATED`, `QUATERNION_JULIA`, `QUATERNION_MANDELBROT`, `QUATERNION_BURNING`, `BURNING_SHIP_3D`, `MENGER_ESCAPE`, `SIERPINSKI_ESCAPE`, `KLEINIAN_INVERSION`, `APOLLONIAN_INVERSION`, `OCTAHEDRAL_BULB`, `TETRAHEDRAL_BULB`.

## Iterated folds and self-similar geometry (24)

These use bounded coordinate recurrences: Menger/Sierpinski folds, Vicsek cross transforms, Cantor coordinate sieves, tetrahedral folds, or rhombic-dodecahedral symmetry. `KOCH_SNOWFLAKE`, `SIERPINSKI_ARROWHEAD`, `DRAGON_CURVE`, `GOSPER_ISLAND`, and `MINKOWSKI_SAUSAGE` use inverse subdivision of their named L-system rules. `TWIN_DRAGON_CURVE` uses the two-map dragon IFS. `HILBERT_CURVE` uses the order-three Hilbert traversal; `MOORE_CURVE` closes that traversal. `PEANO_CURVE` is an explicit 9x9 serpentine grid approximation and is named as such in this catalog, not presented as the exact recursive Peano limit. `KOCH_ISLAND` thresholds a bounded Koch-boundary field. Tetrahedral, foam, carpet, and sieve entries are voxel adaptations, not exact fractal dimension or analytic signed-distance evaluations.

`MENGER_CUBE_SIEVE`, `MENGER_TETRA_SIEVE`, `MENGER_DIAGONAL_SIEVE`, `SIERPINSKI_TETRAHEDRON`, `SIERPINSKI_OCTAHEDRON`, `SIERPINSKI_CARPET`, `VICSEK_CROSS`, `VICSEK_DIAGONAL`, `CANTOR_DUST`, `CANTOR_CROSS`, `CANTOR_LADDER`, `KOCH_SNOWFLAKE`, `MOORE_CURVE`, `KOCH_ISLAND`, `SIERPINSKI_ARROWHEAD`, `DRAGON_CURVE`, `TWIN_DRAGON_CURVE`, `GOSPER_ISLAND`, `PEANO_CURVE`, `HILBERT_CURVE`, `MINKOWSKI_SAUSAGE`, `TETRIX_PYRAMID`, `TETRAHEDRAL_FOAM`, `RHOMBIC_DODECA_SIEVE`.

## Maps and attractor-derived fields (16)

Each map is iterated for a fixed number of steps and its bounded orbit projection becomes the scalar field. Barnsley fern uses probability-selected affine contractions with seed-driven deterministic choices. Clifford, de Jong, Ikeda, Gingerbreadman, Henon, Lozi, standard, Arnold cat, sine, tent, Duffing, Chua, Lorenz, Rossler, and Bedhead use their named map/flow equations or standard discrete approximation. These are orbit-density/coordinate fields, not analytic signed-distance functions of the attractor.

`BARNSLEY_FERN`, `CLIFFORD_ATTRACTOR`, `DE_JONG_ATTRACTOR`, `IKEDA_ATTRACTOR`, `GINGERBREADMAN_MAP`, `HENON_ATTRACTOR`, `LOZI_ATTRACTOR`, `STANDARD_MAP`, `ARNOLD_CAT_MAP`, `SINE_MAP`, `TENT_MAP`, `DUFFING_MAP`, `CHUA_ATTRACTOR`, `LORENZ_ATTRACTOR`, `ROSSLER_ATTRACTOR`, `BEDHEAD_ATTRACTOR`.

## Formula references

- Complex escape, Newton and polynomial basins: [Ultrafractal, Standard Magnet 1 Julia](https://www.ultrafractal.com/formulas/reference/Standard/Standard_Magnet1Julia.html), [Wolfram MathWorld, Mandelbrot Set](https://mathworld.wolfram.com/MandelbrotSet.html), [Newton's Method](https://mathworld.wolfram.com/NewtonsMethod.html).
- Fractal formula families and escape-time/dIFS distinction: [Mandelbulb3D formula types](https://en.wikibooks.org/wiki/Mandelbulb3D/Reference/Formulas/Formula_types), [gannjondal/mb3d-formulas](https://github.com/gannjondal/mb3d-formulas).
- L-system and space-filling constructions: [Paul Bourke, Fractals](https://www.paulbourke.org/fractals/), [Gosper curve](https://en.wikipedia.org/wiki/Gosper_curve), [Hilbert curve](https://en.wikipedia.org/wiki/Hilbert_curve), [Dragon curve](https://en.wikipedia.org/wiki/Dragon_curve).
- Attractor equations and map definitions: [Paul Bourke, Strange Attractors](https://www.paulbourke.org/fractals/), [Clifford Attractor](https://paulbourke.net/fractals/clifford/), [Ikeda map](https://en.wikipedia.org/wiki/Ikeda_map), [H%C3%A9non_map](https://en.wikipedia.org/wiki/H%C3%A9non_map), [R%C3%B6ssler_attractor](https://en.wikipedia.org/wiki/R%C3%B6ssler_attractor), [Lorenz system](https://en.wikipedia.org/wiki/Lorenz_system).
