package nachos.userprog;

import nachos.machine.*;
import nachos.threads.*;
import nachos.userprog.*;
import nachos.vm.*;

import java.io.EOFException;

/**
 * Encapsulates the state of a user process that is not contained in its user
 * thread (or threads). This includes its address translation state, a file
 * table, and information about the program being executed.
 * 
 * <p>
 * This class is extended by other classes to support additional functionality
 * (such as additional syscalls).
 * 
 * @see nachos.vm.VMProcess
 * @see nachos.network.NetProcess
 */
public class UserProcess {
	/**
	 * Allocate a new process.
	 */
	public UserProcess() {
		pageTable = null;
	}

	/**
	 * Allocate and return a new process of the correct class. The class name is
	 * specified by the <tt>nachos.conf</tt> key
	 * <tt>Kernel.processClassName</tt>.
	 * 
	 * @return a new process of the correct class.
	 */
	public static UserProcess newUserProcess() {
	        String name = Machine.getProcessClassName ();

		// If Lib.constructObject is used, it quickly runs out
		// of file descriptors and throws an exception in
		// createClassLoader.  Hack around it by hard-coding
		// creating new processes of the appropriate type.

		if (name.equals ("nachos.userprog.UserProcess")) {
		    return new UserProcess ();
		} else if (name.equals ("nachos.vm.VMProcess")) {
		    return new VMProcess ();
		} else {
		    return (UserProcess) Lib.constructObject(Machine.getProcessClassName());
		}
	}

	/**
	 * Execute the specified program with the specified arguments. Attempts to
	 * load the program, and then forks a thread to run it.
	 * 
	 * @param name the name of the file containing the executable.
	 * @param args the arguments to pass to the executable.
	 * @return <tt>true</tt> if the program was successfully executed.
	 */
	public boolean execute(String name, String[] args) {
		if (!load(name, args))
			return false;

		// Added by: Anita Roese - count this process as running (protected update)
		boolean intStatus = Machine.interrupt().disable();
		activeProcesses++;
		Machine.interrupt().restore(intStatus);

		thread = new UThread(this);
		thread.setName(name).fork();

		return true;
	}

	/**
	 * Save the state of this process in preparation for a context switch.
	 * Called by <tt>UThread.saveState()</tt>.
	 */
	public void saveState() {
	}

	/**
	 * Restore the state of this process after a context switch. Called by
	 * <tt>UThread.restoreState()</tt>.
	 */
	public void restoreState() {
		Machine.processor().setPageTable(pageTable);
	}

	/**
	 * Read a null-terminated string from this process's virtual memory. Read at
	 * most <tt>maxLength + 1</tt> bytes from the specified address, search for
	 * the null terminator, and convert it to a <tt>java.lang.String</tt>,
	 * without including the null terminator. If no null terminator is found,
	 * returns <tt>null</tt>.
	 * 
	 * @param vaddr the starting virtual address of the null-terminated string.
	 * @param maxLength the maximum number of characters in the string, not
	 * including the null terminator.
	 * @return the string read, or <tt>null</tt> if no null terminator was
	 * found.
	 */
	public String readVirtualMemoryString(int vaddr, int maxLength) {
		Lib.assertTrue(maxLength >= 0);

		byte[] bytes = new byte[maxLength + 1];

		int bytesRead = readVirtualMemory(vaddr, bytes);

		for (int length = 0; length < bytesRead; length++) {
			if (bytes[length] == 0)
				return new String(bytes, 0, length);
		}

		return null;
	}

	/**
	 * Transfer data from this process's virtual memory to all of the specified
	 * array. Same as <tt>readVirtualMemory(vaddr, data, 0, data.length)</tt>.
	 * 
	 * @param vaddr the first byte of virtual memory to read.
	 * @param data the array where the data will be stored.
	 * @return the number of bytes successfully transferred.
	 */
	public int readVirtualMemory(int vaddr, byte[] data) {
		return readVirtualMemory(vaddr, data, 0, data.length);
	}

	/**
	 * Transfer data from this process's virtual memory to the specified array.
	 * This method handles address translation details. This method must
	 * <i>not</i> destroy the current process if an error occurs, but instead
	 * should return the number of bytes successfully copied (or zero if no data
	 * could be copied).
	 * 
	 * @param vaddr the first byte of virtual memory to read.
	 * @param data the array where the data will be stored.
	 * @param offset the first byte to write in the array.
	 * @param length the number of bytes to transfer from virtual memory to the
	 * array.
	 * @return the number of bytes successfully transferred.
	 */
	public int readVirtualMemory(int vaddr, byte[] data, int offset, int length) {
			Lib.assertTrue(offset >= 0 && length >= 0
					&& offset <= data.length - length);

			byte[] memory = Machine.processor().getMemory();
			int total = 0;

			if (vaddr < 0 || pageTable == null) {
				return 0;
			}

			while (total < length) {
				int vpn = vaddr / pageSize;
				int pageOffset = vaddr % pageSize;

				if (vaddr < 0 || vpn >= pageTable.length) {
					break;
				}

				TranslationEntry entry = pageTable[vpn];

				if (entry == null || !entry.valid) {
					break;
				}

				int ppn = entry.ppn;

				if (ppn < 0 || ppn >= Machine.processor().getNumPhysPages()) {
					break;
				}

				int paddr = ppn * pageSize + pageOffset;

				int amount = Math.min(length - total,
						pageSize - pageOffset);

				System.arraycopy(memory, paddr, data,
						offset + total, amount);

				entry.used = true;

				total += amount;
				vaddr += amount;
			}

			return total;

	}

	/**
	 * Transfer all data from the specified array to this process's virtual
	 * memory. Same as <tt>writeVirtualMemory(vaddr, data, 0, data.length)</tt>.
	 * 
	 * @param vaddr the first byte of virtual memory to write.
	 * @param data the array containing the data to transfer.
	 * @return the number of bytes successfully transferred.
	 */
	public int writeVirtualMemory(int vaddr, byte[] data) {
		return writeVirtualMemory(vaddr, data, 0, data.length);
	}

	/**
	 * Transfer data from the specified array to this process's virtual memory.
	 * This method handles address translation details. This method must
	 * <i>not</i> destroy the current process if an error occurs, but instead
	 * should return the number of bytes successfully copied (or zero if no data
	 * could be copied).
	 * 
	 * @param vaddr the first byte of virtual memory to write.
	 * @param data the array containing the data to transfer.
	 * @param offset the first byte to transfer from the array.
	 * @param length the number of bytes to transfer from the array to virtual
	 * memory.
	 * @return the number of bytes successfully transferred.
	 */
	public int writeVirtualMemory(int vaddr, byte[] data, int offset, int length) {

			Lib.assertTrue(offset >= 0 && length >= 0
					&& offset <= data.length - length);

			byte[] memory = Machine.processor().getMemory();
			int total = 0;

			if (vaddr < 0 || pageTable == null) {
				return 0;
			}

			while (total < length) {
				int vpn = vaddr / pageSize;
				int pageOffset = vaddr % pageSize;

				if (vaddr < 0 || vpn >= pageTable.length) {
					break;
				}

				TranslationEntry entry = pageTable[vpn];

				if (entry == null || !entry.valid || entry.readOnly) {
					break;
				}

				int ppn = entry.ppn;

				if (ppn < 0 || ppn >= Machine.processor().getNumPhysPages()) {
					break;
				}

				int paddr = ppn * pageSize + pageOffset;

				int amount = Math.min(length - total,
						pageSize - pageOffset);

				System.arraycopy(data, offset + total,
						memory, paddr, amount);

				entry.used = true;
				entry.dirty = true;

				total += amount;
				vaddr += amount;
			}

			return total;

	}

	/**
	 * Load the executable with the specified name into this process, and
	 * prepare to pass it the specified arguments. Opens the executable, reads
	 * its header information, and copies sections and arguments into this
	 * process's virtual memory.
	 * 
	 * @param name the name of the file containing the executable.
	 * @param args the arguments to pass to the executable.
	 * @return <tt>true</tt> if the executable was successfully loaded.
	 */
	private boolean load(String name, String[] args) {
		Lib.debug(dbgProcess, "UserProcess.load(\"" + name + "\")");

		OpenFile executable = ThreadedKernel.fileSystem.open(name, false);
		if (executable == null) {
			Lib.debug(dbgProcess, "\topen failed");
			return false;
		}

		try {
			coff = new Coff(executable);
		}
		catch (EOFException e) {
			executable.close();
			Lib.debug(dbgProcess, "\tcoff load failed");
			return false;
		}

		// make sure the sections are contiguous and start at page 0
		numPages = 0;
		for (int s = 0; s < coff.getNumSections(); s++) {
			CoffSection section = coff.getSection(s);
			if (section.getFirstVPN() != numPages) {
				coff.close();
				Lib.debug(dbgProcess, "\tfragmented executable");
				return false;
			}
			numPages += section.getLength();
		}

		// make sure the argv array will fit in one page
		byte[][] argv = new byte[args.length][];
		int argsSize = 0;
		for (int i = 0; i < args.length; i++) {
			argv[i] = args[i].getBytes();
			// 4 bytes for argv[] pointer; then string plus one for null byte
			argsSize += 4 + argv[i].length + 1;
		}
		if (argsSize > pageSize) {
			coff.close();
			Lib.debug(dbgProcess, "\targuments too long");
			return false;
		}

		// program counter initially points at the program entry point
		initialPC = coff.getEntryPoint();

		// next comes the stack; stack pointer initially points to top of it
		numPages += stackPages;
		initialSP = numPages * pageSize;

		// and finally reserve 1 page for arguments
		numPages++;

		if (!loadSections())
			return false;

		// store arguments in last page
		int entryOffset = (numPages - 1) * pageSize;
		int stringOffset = entryOffset + args.length * 4;

		this.argc = args.length;
		this.argv = entryOffset;

		for (int i = 0; i < argv.length; i++) {
			byte[] stringOffsetBytes = Lib.bytesFromInt(stringOffset);
			Lib.assertTrue(writeVirtualMemory(entryOffset, stringOffsetBytes) == 4);
			entryOffset += 4;
			Lib.assertTrue(writeVirtualMemory(stringOffset, argv[i]) == argv[i].length);
			stringOffset += argv[i].length;
			Lib.assertTrue(writeVirtualMemory(stringOffset, new byte[] { 0 }) == 1);
			stringOffset += 1;
		}

		return true;
	}

	/**
	 * Allocates memory for this process, and loads the COFF sections into
	 * memory. If this returns successfully, the process will definitely be run
	 * (this is the last step in process initialization that can fail).
	 * 
	 * @return <tt>true</tt> if the sections were successfully loaded.
	 */
	protected boolean loadSections() {

		UserKernel.pageLock.acquire();

		if (numPages > UserKernel.freePages.size()) {
			UserKernel.pageLock.release();
			coff.close();
			Lib.debug(dbgProcess, "\tinsufficient physical memory");
			return false;
		}

		pageTable = new TranslationEntry[numPages];

		for (int i = 0; i < numPages; i++) {
			int ppn = UserKernel.freePages.removeFirst();

			pageTable[i] = new TranslationEntry(
					i, ppn, true, false, false, false);
		}

		UserKernel.pageLock.release();

		byte[] memory = Machine.processor().getMemory();

		for (int i = 0; i < numPages; i++) {
			int start = pageTable[i].ppn * pageSize;

			for (int j = 0; j < pageSize; j++) {
				memory[start + j] = 0;
			}
		}

		for (int s = 0; s < coff.getNumSections(); s++) {
			CoffSection section = coff.getSection(s);

			for (int i = 0; i < section.getLength(); i++) {
				int vpn = section.getFirstVPN() + i;
				int ppn = pageTable[vpn].ppn;

				pageTable[vpn].readOnly = section.isReadOnly();

				section.loadPage(i, ppn);
			}
		}

		return true;
	}

	/**
	 * Release any resources allocated by <tt>loadSections()</tt>.
	 */
	protected void unloadSections() {

			if (pageTable == null) {
				return;
			}

			UserKernel.pageLock.acquire();

			for (int i = 0; i < pageTable.length; i++) {
				if (pageTable[i].valid) {
					UserKernel.freePages.add(pageTable[i].ppn);
					pageTable[i].valid = false;
				}
			}

			UserKernel.pageLock.release();

			pageTable = null;

			coff.close();


	}

	/**
	 * Initialize the processor's registers in preparation for running the
	 * program loaded into this process. Set the PC register to point at the
	 * start function, set the stack pointer register to point at the top of the
	 * stack, set the A0 and A1 registers to argc and argv, respectively, and
	 * initialize all other registers to 0.
	 */
	public void initRegisters() {
		Processor processor = Machine.processor();

		// by default, everything's 0
		for (int i = 0; i < processor.numUserRegisters; i++)
			processor.writeRegister(i, 0);

		// initialize PC and SP according
		processor.writeRegister(Processor.regPC, initialPC);
		processor.writeRegister(Processor.regSP, initialSP);

		// initialize the first two argument registers to argc and argv
		processor.writeRegister(Processor.regA0, argc);
		processor.writeRegister(Processor.regA1, argv);
	}

	/**
	 * Handle the halt() system call.
	 */
	private int handleHalt() {

		Machine.halt();

		Lib.assertNotReached("Machine.halt() did not halt machine!");
		return 0;
	}

	/*
	 * Modified by: Anita Roese
	 *
	 * Implements the exit system call for multiprogramming. Releases the
	 * process's memory, decrements the active process count, and halts the
	 * kernel only if this was the last running process.
	 */
	private int handleExit(int status) {
		// Do not remove this call to the autoGrader...
		Machine.autoGrader().finishingCurrentProcess(status);
		// ...and leave it as the top of handleExit so that we
		// can grade your implementation.

		// 1. Return this process's physical pages to the free list.
		unloadSections();

		// 2. One less process is running. Check if it was the last one.
		boolean intStatus = Machine.interrupt().disable();
		activeProcesses--;
		boolean isLastProcess = (activeProcesses == 0);
		Machine.interrupt().restore(intStatus);

		Lib.debug(dbgProcess, "UserProcess.handleExit (" + status
				+ "), processes still running: " + activeProcesses);

		// 3. Last process shuts down the kernel; otherwise only this thread ends.
		if (isLastProcess)
			Kernel.kernel.terminate();
		else
			KThread.finish();

		return 0;
	}

	/*
	 * Implemented by: Anita Roese
	 *
	 * Implements the exec system call. Reads the executable's file name
	 * from the calling process's virtual memory, creates a new child
	 * process, and starts it running alongside the parent.
	 * Returns 0 on success, or -1 if the file name or program cannot be loaded.
	 */
	private int handleExec(int vaddr, int a1, int a2) {
		// 1. Read the program's file name (e.g. "matmult.coff") from user memory.
		String fileName = readVirtualMemoryString(vaddr, 256);
		if (fileName == null)
			return -1;

		Lib.debug(dbgProcess, "UserProcess.handleExec (" + fileName + ")");

		// 2. Create a new, empty process object.
		UserProcess child = UserProcess.newUserProcess();

		// 3. Load the program into memory and start it running in its own thread.
		//    Our test programs take no arguments, so we pass an empty array.
		if (!child.execute(fileName, new String[0]))
			return -1;

		return 0;
	}

	/*
	 * Implemented by: Pierce Dugas
	 *
	 * Implements the write system call for console output.
	 * Retrieves data from virtual memory, validates requests,
	 * handles partial memory reads, and writes data through
	 * the synchronized console.
	 */
	private int handleWrite(int fd, int a0, int a1) {

		// Validate the file descriptor, address, and size.
		if (fd != 1 || a0 < 0 || a1 < 0) {
			return -1;
		}
		// returns if no bytes need to be written
		if (a1 == 0) {
			return 0;
		}
		// limits the temporary buffer to one page to avoid any unnecessary memory allocation.
		byte[] buffer = new byte[Math.min(a1, pageSize)];

		//keeps track of number of bytes that's successfully written
		int totalWritten = 0;


		// will continue writing until the request is completed
		// an invalid memory location is found
		while (totalWritten < a1) {


			//bytes that can be read at a time
			int amount = Math.min(buffer.length,
					a1 - totalWritten);


			//pulls data from process's virtual memory
			int bytesRead = readVirtualMemory(
					a0 + totalWritten, buffer, 0, amount);


			//returns error, otherwise returns number of bytes written
			if (bytesRead == 0) {
				return totalWritten == 0 ? -1 : totalWritten;


				//writes bytes to synchronized console,
				// while bitmask preserves unsigned byte value
			} for (int i = 0; i < bytesRead; i++) {
				UserKernel.console.writeByte(buffer[i] & 0xFF);
			}
			totalWritten += bytesRead;
			if (bytesRead < amount) {
				break;
			}
		}
		//returns actual number of bytes written to console.
		return totalWritten;
		}


	private static final int syscallHalt = 0, syscallExit = 1, syscallExec = 2,
			syscallJoin = 3, syscallCreate = 4, syscallOpen = 5,
			syscallRead = 6, syscallWrite = 7, syscallClose = 8,
			syscallUnlink = 9;

	/**
	 * Handle a syscall exception. Called by <tt>handleException()</tt>. The
	 * <i>syscall</i> argument identifies which syscall the user executed:
	 * 
	 * <table>
	 * <tr>
	 * <td>syscall#</td>
	 * <td>syscall prototype</td>
	 * </tr>
	 * <tr>
	 * <td>0</td>
	 * <td><tt>void halt();</tt></td>
	 * </tr>
	 * <tr>
	 * <td>1</td>
	 * <td><tt>void exit(int status);</tt></td>
	 * </tr>
	 * <tr>
	 * <td>2</td>
	 * <td><tt>int  exec(char *name, int argc, char **argv);
	 * 								</tt></td>
	 * </tr>
	 * <tr>
	 * <td>3</td>
	 * <td><tt>int  join(int pid, int *status);</tt></td>
	 * </tr>
	 * <tr>
	 * <td>4</td>
	 * <td><tt>int  creat(char *name);</tt></td>
	 * </tr>
	 * <tr>
	 * <td>5</td>
	 * <td><tt>int  open(char *name);</tt></td>
	 * </tr>
	 * <tr>
	 * <td>6</td>
	 * <td><tt>int  read(int fd, char *buffer, int size);
	 * 								</tt></td>
	 * </tr>
	 * <tr>
	 * <td>7</td>
	 * <td><tt>int  write(int fd, char *buffer, int size);
	 * 								</tt></td>
	 * </tr>
	 * <tr>
	 * <td>8</td>
	 * <td><tt>int  close(int fd);</tt></td>
	 * </tr>
	 * <tr>
	 * <td>9</td>
	 * <td><tt>int  unlink(char *name);</tt></td>
	 * </tr>
	 * </table>
	 * 
	 * @param syscall the syscall number.
	 * @param a0 the first syscall argument.
	 * @param a1 the second syscall argument.
	 * @param a2 the third syscall argument.
	 * @param a3 the fourth syscall argument.
	 * @return the value to be returned to the user.
	 */
	public int handleSyscall(int syscall, int a0, int a1, int a2, int a3) {
		switch (syscall) {
		case syscallHalt:
			return handleHalt();
		case syscallExit:
			return handleExit(a0);
			//routes write system call to handleWrite
			//utilizing file descriptor, virtual address, and byte count.
		case syscallExec:
			return handleExec(a0, a1, a2);

			case syscallWrite:
				return handleWrite(a0, a1, a2);

		default:
			Lib.debug(dbgProcess, "Unknown syscall " + syscall);
			Lib.assertNotReached("Unknown system call!");
		}
		return 0;
	}

	/**
	 * Handle a user exception. Called by <tt>UserKernel.exceptionHandler()</tt>
	 * . The <i>cause</i> argument identifies which exception occurred; see the
	 * <tt>Processor.exceptionZZZ</tt> constants.
	 * 
	 * @param cause the user exception that occurred.
	 */
	public void handleException(int cause) {
		Processor processor = Machine.processor();

		switch (cause) {
		case Processor.exceptionSyscall:
			int result = handleSyscall(processor.readRegister(Processor.regV0),
					processor.readRegister(Processor.regA0),
					processor.readRegister(Processor.regA1),
					processor.readRegister(Processor.regA2),
					processor.readRegister(Processor.regA3));
			processor.writeRegister(Processor.regV0, result);
			processor.advancePC();
			break;

		default:
			Lib.debug(dbgProcess, "Unexpected exception: "
					+ Processor.exceptionNames[cause]);
			Lib.assertNotReached("Unexpected exception");
		}
	}

	/** The program being run by this process. */
	protected Coff coff;

	/** This process's page table. */
	protected TranslationEntry[] pageTable;

	/** The number of contiguous pages occupied by the program. */
	protected int numPages;

	/** The number of pages in the program's stack. */
	protected final int stackPages = 8;

	/** The thread that executes the user-level program. */
        protected UThread thread;
    
	private int initialPC, initialSP;

	private int argc, argv;

	private static final int pageSize = Processor.pageSize;

	private static final char dbgProcess = 'a';

	/** Added by: Anita Roese - number of user processes currently running. Shared by all processes. */
	private static int activeProcesses = 0;
}
