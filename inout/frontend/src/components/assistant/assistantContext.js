import { createContext, useContext } from 'react';

export const AssistantContext = createContext(null);

export function useAssistant() {
  return useContext(AssistantContext);
}
