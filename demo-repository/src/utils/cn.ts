// Values accepted by cn(): strings, numbers, falsy values, {class: condition} maps and nested arrays.
type ClassDictionary = Record<string, boolean | null | undefined>;

export type ClassValue =
  | string
  | number
  | null
  | false
  | undefined
  | ClassDictionary
  | ClassValue[];

// True for a {className: condition} object.
const isDictionary = (value: ClassValue): value is ClassDictionary =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

// Join CSS class names, skipping falsy values (a small clsx-style helper).
export const cn = (...inputs: ClassValue[]): string => {
  const classes: string[] = [];

  inputs.forEach((input) => {
    if (!input) return;

    if (typeof input === 'string' || typeof input === 'number') {
      classes.push(String(input));
      return;
    }

    if (Array.isArray(input)) {
      const nested = cn(...input);
      if (nested) {
        classes.push(nested);
      }
      return;
    }

    if (isDictionary(input)) {
      Object.entries(input).forEach(([className, condition]) => {
        if (condition) {
          classes.push(className);
        }
      });
    }
  });

  return classes.join(' ');
};

export default cn;
