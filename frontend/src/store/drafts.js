import { create } from 'zustand';

// Files and object URLs live only for this signed-in tab, never in browser storage.
const empty = { text: '', files: [], reply: null, progress: null };
const drafts = create(() => ({}));

export function useDraft(id, field) {
  const value = drafts(state => (state[id] ?? empty)[field]);
  const epoch = generation;
  const update = next => drafts.setState(state => {
    if (epoch !== generation) return state;
    const draft = state[id] ?? empty;
    return { [id]: { ...draft, [field]: typeof next === 'function' ? next(draft[field]) : next } };
  });
  return [value, update];
}

let generation = 0;
export function clearDrafts() {
  generation++;
  for (const draft of Object.values(drafts.getState())) {
    for (const item of draft.files) if (item.previewUrl) URL.revokeObjectURL(item.previewUrl);
  }
  drafts.setState({}, true);
}
