import { useEffect, useRef, useState, useCallback } from 'react';
import SockJS from 'sockjs-client';
import Stomp from 'stompjs';

export const useWebSocket = () => {
  const [connections, setConnections] = useState([]);
  const [blocks, setBlocks] = useState([]);
  const [connected, setConnected] = useState(false);
  const stompClientRef = useRef(null);

  const connect = useCallback(() => {
    const socket = new SockJS('/ws');
    const stompClient = Stomp.over(socket);
    stompClient.debug = () => {};

    stompClient.connect(
      {},
      () => {
        setConnected(true);
        stompClient.subscribe('/topic/connections', (message) => {
          const connection = JSON.parse(message.body);
          setConnections((prev) => [connection, ...prev].slice(0, 100));
        });
        stompClient.subscribe('/topic/blocks', (message) => {
          const block = JSON.parse(message.body);
          setBlocks((prev) => {
            const filtered = prev.filter((b) => b.instructionId !== block.instructionId);
            return [block, ...filtered].slice(0, 50);
          });
        });
      },
      (error) => {
        console.error('WebSocket connection error:', error);
        setConnected(false);
        setTimeout(connect, 5000);
      }
    );

    stompClientRef.current = stompClient;
  }, []);

  const disconnect = useCallback(() => {
    if (stompClientRef.current) {
      stompClientRef.current.disconnect();
      setConnected(false);
    }
  }, []);

  useEffect(() => {
    connect();
    return () => disconnect();
  }, [connect, disconnect]);

  return { connections, blocks, connected, setConnections, setBlocks };
};

export default useWebSocket;
