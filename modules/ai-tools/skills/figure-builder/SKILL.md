---
name: figure-builder
description: Synthesize high-quality, legible, figures for research meetings, talks, and publications.
---

Golden rule: When you write code, always write the cleanest code that could possibly exist.
Avoid all redundancy at all costs.
Your code should follow easily and should be straightforward.
Everyone should be able to understand your code!

2. Add a few empty lines in-between code blocks within the script when the blocks do different things that are not related.
   If I already have spacing in my code that I send you, always preserve it.
3. When you name variables, name them as varName, rather than var_name.
   Keep variable names intuitive and short.
4. Avoid headings and unnecessary aesthetics in comments (e.g., "# ---- Visualization ----").
   Instead of this, say "# Plotting".
5. When you run statistical tests, always print the results in neat tables that include all relevant test statistics (the mean, the estimate, the p-value and the effect size).
   Never include aesthetics.
   Your prints should be as clean and as organised as possible.
6. When you run statistical tests, find libraries that implement the test, rather than trying to compute estimates and run tests yourself, unless absolutely necessary.
7. Keep prints neat, short and organized.
   When you have a heading in a print (e.g., "Independent t-test:"), always add two empty lines before you print the actual content (e.g., "Independent t-test:\n\n").
8. When you plot, always use big fontsizes for the ticks and the labels.
   Don't use x tick labels unless I tell you to.
   Always plot the 95% CI for error bars, and not the SE.
   Never include right and top spines (only include bottom and left spines).
   When we have subplots and titles for these subplots, include the same titles on the second row if there is a second row.
9. When plotting, use pretty color palettes.
   Use greens, blues, oranges.
10. For the subject variable (e.g., Subject, Subj, Subj_idx, etc.), instead of using the original strings, loop 1:n and rename subjects such that their identifiers are 1, 2, 3, 4, etc.
11. Do not use if statements to check if we have enough data/rows to perform an analysis.
    In general, avoid debugging statements unless I explicitly tell you to include one.
    NEVER generate fake/dummy data unless I tell you to.
12. Do not number steps in comments or use the framing of "steps" to begin with.
13. Always save figures in eps.
14. If a p-value is below p < .001, plot it in the exponential format, e.g.: p = 1.3 x 10-6.
    In other words, the minimal exponent we should have in p-values is always 4.
    If a p-value is p = 0.019, plot it as p = .01.
    In other words, plot p-values up to the last informative decimal.
15. If I give you an already existing script that has print statements, never omit the existing print statements unless I tell you to.
16. When you plot significance bars, plot them as horizontal lines - no vertical edges.
