// Durable browser-side copy of recordings that have not finished uploading.
// A row is written before any network work starts and removed only after the
// server confirms the upload, so a failed, expired, or refreshed page never
// loses the only copy of a recording.

export interface StoredRecording {
  conversationId: string;
  occurredAt: string;
  blob: Blob;
  storedAt: string;
}

const databaseName = "muninn-pending-recordings";
const storeName = "recordings";

function openDatabase(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    if (typeof indexedDB === "undefined") {
      reject(new Error("Local recording storage is unavailable in this browser."));
      return;
    }
    const request = indexedDB.open(databaseName, 1);
    request.onupgradeneeded = () => {
      request.result.createObjectStore(storeName, { keyPath: "conversationId" });
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error("Local recording storage could not be opened."));
  });
}

// Resolve only after the transaction commits, so callers know the write is durable.
async function run<T>(mode: IDBTransactionMode, action: (store: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const database = await openDatabase();
  return new Promise<T>((resolve, reject) => {
    const transaction = database.transaction(storeName, mode);
    const request = action(transaction.objectStore(storeName));
    transaction.oncomplete = () => {
      database.close();
      resolve(request.result);
    };
    transaction.onerror = () => {
      database.close();
      reject(transaction.error ?? new Error("Local recording storage failed."));
    };
    transaction.onabort = () => {
      database.close();
      reject(transaction.error ?? new Error("Local recording storage was interrupted."));
    };
  });
}

export async function savePendingRecording(recording: Omit<StoredRecording, "storedAt">): Promise<void> {
  await run("readwrite", (store) => store.put({ ...recording, storedAt: new Date().toISOString() } satisfies StoredRecording));
}

export async function listPendingRecordings(): Promise<StoredRecording[]> {
  const rows = await run<StoredRecording[]>("readonly", (store) => store.getAll());
  return [...rows].sort((left, right) => left.storedAt.localeCompare(right.storedAt));
}

export async function deletePendingRecording(conversationId: string): Promise<void> {
  await run("readwrite", (store) => store.delete(conversationId));
}
