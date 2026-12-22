// Indices are persisted in draw history. Keep 0–6 stable, including the bonus relay at 6.
export const paths = [
  [0], [1], [2], [3], [0, 1], [2, 3], [0, 1, 2, 3],
  [0, 2], [1, 3], [0, 3], [1, 2],
];

// The two draws after each game cover all four courses exactly once.
export const pairOrder = [4, 5, 7, 8, 9, 10];
export const singleCourses = [0, 1, 2, 3];
export const fullRelay = 6;

const names = ['Wheel of fortune', 'BubblePop', 'Pot of greed', 'Yoru ni Kakeru'];
export const courses = paths.map((parts) =>
  parts.length === 1 ? names[parts[0]] : parts.map((part) => part + 1).join(' → '),
);
